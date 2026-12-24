/*
 * Copyright 2026 杭州开云集致科技有限公司
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.clougence.clouddm.component.resultfile;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.time.*;
import java.util.function.Consumer;

import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.utils.ObjectUtils;
import com.clougence.utils.io.IOUtils;
import com.clougence.utils.io.bytes.BytesIO;

public abstract class ResultSetOutputStream extends OutputStream {

    private static final byte[] UTF8_NAME_BYTES     = StandardCharsets.UTF_8.name().getBytes(StandardCharsets.US_ASCII);
    private static final byte[] UTF8_NAME_LEN_BYTES = new byte[] { 0x01, (byte) UTF8_NAME_BYTES.length };

    private final ByteOrder     byteOrder;
    private long                lastRowHeaderPos    = 0;
    private long                lastDataHeadPos     = 0;
    private long                currentPos          = 0;
    private ReaderOptions       fileOptions;
    private long                streamValueStart;
    //
    private long                requiredBytes       = 0;
    private boolean             writingRow          = false;
    private boolean             writingData         = false;
    private boolean             writingDataAsStream = false;
    private long                counterRows         = 0;
    private long                counterData         = 0;
    private CharBuffer          streamCharBuffer;
    private ByteBuffer          streamByteBuffer;
    private CharsetEncoder      utf8ReportEncoder;
    private CharsetEncoder      utf8ReplaceEncoder;
    private byte[]              blobCopyBuffer;

    public ResultSetOutputStream(ByteOrder order){
        this.byteOrder = order == null ? ByteOrder.BIG_ENDIAN : order;
    }

    protected void initStream(boolean append) throws IOException {
        long initPos = this.initFilePosition();

        if (!append) {
            this.setLength(8);
            this.currentPos = 8;
            initPos = 8;
        }

        this.lastRowHeaderPos = initPos;
        this.lastDataHeadPos = initPos;
        this.currentPos = initPos;
    }

    protected abstract long initFilePosition() throws IOException;

    protected abstract void setBytes(long offset, byte b) throws IOException;

    protected abstract void setBytes(long offset, byte[] b, int off, int length) throws IOException;

    protected abstract void setLength(long length) throws IOException;

    @Override
    public void close() throws IOException {
        this.closeRow();
        this.flush();
    }

    @Override
    public void flush() throws IOException {
        byte[] lenBytes = buildBytes(8, bb -> {
            bb.writeInt64(this.counterRows);
        });
        this.setBytes(0, lenBytes, 0, lenBytes.length);
    }

    //
    // for write row
    //

    public void newRow() throws IOException {
        if (this.writingRow) {
            this.closeRow();
        }

        this.lastRowHeaderPos = this.currentPos;

        this.setLength(this.currentPos + 17);
        this.currentPos += 17;

        this.writingRow = true;
        this.counterRows++;
        this.counterData = 0;
    }

    public void closeRow() throws IOException {
        if (this.writingRow) {
            this.finishData();

            byte[] lenBytes = buildBytes(17, bb -> {
                bb.writeByte((byte) 0);// row tag
                bb.writeInt64(this.counterData);// row dataCount
                bb.writeInt64(this.currentPos - this.lastRowHeaderPos);
            });
            this.setBytes(this.lastRowHeaderPos, lenBytes, 0, lenBytes.length);

            this.writingRow = false;
            this.counterData = 0;
        }
    }

    public void discardRow() throws IOException {
        if (this.writingRow) {
            if (this.currentPos != this.lastRowHeaderPos) {
                this.setLength(this.lastRowHeaderPos);
            }

            this.currentPos = this.lastRowHeaderPos;
            this.requiredBytes = 0;
            this.writingRow = false;
            this.writingData = false;
            this.writingDataAsStream = false;
            this.counterRows--;
            this.counterData = 0;
        }
    }

    //
    // for write data
    //

    private void checkNextData(long length) throws IOException {
        ObjectUtils.checkPositiveOrZero(length, "length must be positive.");

        if (!this.writingRow) {
            throw new IOException("no row is being written.");
        }

        if (this.writingData) {
            throw new IOException("the previous data writing has not finish.");
        }
    }

    private byte[] buildDataHeader(byte tag, byte typeHeader, boolean isNull, long dataLength) {
        byte[] headerNoLength = new byte[] { (byte) (0xFF & (typeHeader >> 4)),//
                                             (byte) (0xFF & (typeHeader << 4)),// 
                                             tag                               //
        };

        if (isNull) {
            return headerNoLength;                                // 0 byte for length
        }

        if (dataLength <= 0xFFL) {
            headerNoLength[1] = (byte) (headerNoLength[1] | 0x01);// 1 byte for length
            return buildBytes(3 + 1, bb -> {
                bb.writeBytes(headerNoLength);
                bb.writeByte((byte) dataLength);
            });
        } else if (dataLength <= 0xFFFFL) {
            headerNoLength[1] = (byte) (headerNoLength[1] | 0x02);// 2 byte for length
            return buildBytes(3 + 2, bb -> {
                bb.writeBytes(headerNoLength);
                bb.writeInt16((short) dataLength);
            });
        } else if (dataLength <= 0xFFFFFFL) {
            headerNoLength[1] = (byte) (headerNoLength[1] | 0x03);// 3 byte for length
            return buildBytes(3 + 3, bb -> {
                bb.writeBytes(headerNoLength);
                bb.writeInt24((int) dataLength);
            });
        } else if (dataLength <= 0xFFFFFFFFL) {
            headerNoLength[1] = (byte) (headerNoLength[1] | 0x04);// 4 byte for length
            return buildBytes(3 + 4, bb -> {
                bb.writeBytes(headerNoLength);
                bb.writeUInt32(dataLength);
            });
        } else {
            headerNoLength[1] = (byte) (headerNoLength[1] | 0x08);// 8 byte for length
            return buildBytes(3 + 8, bb -> {
                bb.writeBytes(headerNoLength);
                bb.writeInt64(dataLength);
            });
        }
    }

    protected void writeDataHeaderWithNull(byte tag, byte typeHeader) throws IOException {
        this.checkNextData(0);

        this.lastDataHeadPos = this.currentPos;

        byte[] header = this.buildDataHeader(tag, typeHeader, true, 0);
        this.setBytes(this.currentPos, header, 0, header.length);
        this.currentPos += header.length;

        this.requiredBytes = 0;
        this.writingData = true;
        this.writingDataAsStream = false;
        this.counterData++;
    }

    /** Enabled after file metadata. Text limits count encoded payload bytes, excluding the charset and length prefix. */
    public void setFileOptions(ReaderOptions options) {
        this.fileOptions = options;
    }

    // Flushing a character encoder in the middle of a value must not sync a partial row to disk.
    protected boolean writingFileValue() {
        return fileOptions != null && writingData;
    }

    protected boolean isFileOnly() { return fileOptions != null; }

    public long position() {
        return currentPos;
    }

    private void checkValueBytes(long bytes) throws ResultSetOverflowException {
        if (fileOptions != null && bytes > fileOptions.getColumnBytesLimit()) {
            long limit = fileOptions.getColumnBytesLimit();
            throw new ResultSetOverflowException("Column exceeds " + limit + " bytes", bytes - limit);
        }
    }

    protected void writeDataHeaderWithSize(byte tag, byte typeHeader, long dataLength) throws IOException {
        this.checkNextData(dataLength);
        if (typeHeader != EntityType.String && typeHeader != EntityType.JsonDoc) {
            checkValueBytes(dataLength);
        }

        this.lastDataHeadPos = this.currentPos;

        byte[] header = this.buildDataHeader(tag, typeHeader, false, dataLength);
        this.setBytes(this.currentPos, header, 0, header.length);
        this.currentPos += header.length;

        this.requiredBytes = dataLength;
        this.writingData = true;
        this.writingDataAsStream = false;
        this.counterData++;
    }

    protected void writeDataHeaderWithStream(byte tag, byte typeHeader) throws IOException {
        this.checkNextData(0);

        this.lastDataHeadPos = this.currentPos;

        byte[] header = this.buildDataHeader(tag, typeHeader, false, Long.MAX_VALUE);
        this.setBytes(this.currentPos, header, 0, header.length);
        this.currentPos += header.length;

        this.requiredBytes = -1;
        this.writingData = true;
        this.writingDataAsStream = true;
        this.streamValueStart = this.currentPos;
        this.counterData++;
    }

    private byte[] buildBytes(int size, Consumer<BytesIO> v) {
        byte[] bytes = new byte[size];
        BytesIO bb = BytesIO.wrap(bytes, true);
        bb = bb.order(this.byteOrder);
        v.accept(bb);
        return bytes;
    }

    //
    // for stream
    //

    private void requiredWritingData(int length) throws IOException {
        if (!this.writingData) {
            throw new IOException("no data in written.");
        }

        if (this.writingDataAsStream && fileOptions != null) {
            fileOptions.checkCanceled();
            checkValueBytes(currentPos - streamValueStart + length);
        }
    }

    /** append data to file */
    public void write(byte b) throws IOException {
        this.requiredWritingData(1);

        if (!this.writingDataAsStream) {
            if (this.requiredBytes == 0) {
                throw new IOException("data length exceeds required bytes: 1 > " + this.requiredBytes);
            }
        }

        this.setBytes(this.currentPos, b);
        this.currentPos += 1;
        this.requiredBytes -= 1;
    }

    /** append data to file */
    @Override
    public void write(int b) throws IOException {
        this.write((byte) b);
    }

    /** append data to file */
    @Override
    public void write(byte[] b) throws IOException {
        this.requiredWritingData(b.length);

        if (!this.writingDataAsStream) {
            if (b.length > this.requiredBytes) {
                throw new IOException("data length exceeds required bytes: " + b.length + " > " + this.requiredBytes);
            }
        }

        this.setBytes(this.currentPos, b, 0, b.length);
        this.currentPos += b.length;
        this.requiredBytes -= b.length;
    }

    /** append data to file */
    @Override
    public void write(byte[] b, int offset, int length) throws IOException {
        this.requiredWritingData(length);

        if (!this.writingDataAsStream) {
            if (length > (b.length - offset)) {
                throw new IOException("there is not enough data in the parameters.");
            }
            if (length > this.requiredBytes) {
                throw new IOException("data length exceeds required bytes: " + length + " > " + this.requiredBytes);
            }
        }

        this.setBytes(this.currentPos, b, offset, length);
        this.currentPos += length;
        this.requiredBytes -= length;
    }

    //
    // for write objects
    //

    public void finishData() throws IOException {
        if (this.writingData) {
            if (this.writingDataAsStream) {
                long dataLen = this.currentPos - this.lastDataHeadPos - 11; // type/length-width/tag + eight-byte length
                byte[] lenBytes = buildBytes(8, bb -> bb.writeInt64(dataLen));

                long dataLenHeader = this.lastDataHeadPos + 3;
                this.setBytes(dataLenHeader, lenBytes, 0, lenBytes.length);
            } else if (this.requiredBytes > 0) {
                this.currentPos += this.requiredBytes;
                this.setLength(this.currentPos);
            }

            this.requiredBytes = 0;
            this.writingData = false;
            this.writingDataAsStream = false;
        }
    }

    public void discardData() throws IOException {
        if (this.writingData) {
            if (this.currentPos != this.lastDataHeadPos) {
                this.setLength(this.lastDataHeadPos);

            }

            this.currentPos = this.lastDataHeadPos;
            this.requiredBytes = 0;
            this.writingData = false;
            this.writingDataAsStream = false;
            this.counterData--;
        }
    }

    private byte[] lengthBytes(long dataLength) {
        ObjectUtils.checkPositiveOrZero(dataLength, "dataLength must be positive.");
        if (dataLength <= 0xFFL) {
            return buildBytes(2, bb -> {
                bb.writeByte((byte) 0x01);      // 1 byte for length
                bb.writeByte((byte) dataLength);
            });
        } else if (dataLength <= 0xFFFFL) {
            return buildBytes(3, bb -> {
                bb.writeByte((byte) 0x02);      // 2 byte for length
                bb.writeInt16((short) dataLength);
            });
        } else if (dataLength <= 0xFFFFFFL) {
            return buildBytes(4, bb -> {
                bb.writeByte((byte) 0x03);      // 3 byte for length
                bb.writeInt24((int) dataLength);
            });
        } else if (dataLength <= 0xFFFFFFFFL) {
            return buildBytes(5, bb -> {
                bb.writeByte((byte) 0x04);      // 4 byte for length
                bb.writeUInt32(dataLength);
            });
        } else {
            return buildBytes(9, bb -> {
                bb.writeByte((byte) 0x08);      // 8 byte for length
                bb.writeInt64(dataLength);
            });
        }
    }

    public void writeBoolean(byte tag, Boolean v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Boolean);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Boolean, 1);
                this.write((byte) (v ? 1 : 0));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeByte(byte tag, Byte v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Byte);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Byte, 1);
                this.write(v);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeShort(byte tag, Short v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Short);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Short, 2);
                this.write(buildBytes(2, bb -> bb.writeInt16(v)));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeInteger(byte tag, Integer v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Integer);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Integer, 4);
                this.write(buildBytes(4, bb -> bb.writeInt32(v)));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeLong(byte tag, Long v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Long);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Long, 8);
                this.write(buildBytes(8, bb -> bb.writeInt64(v)));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeBigInteger(byte tag, BigInteger v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.BigInteger);
            } else {
                byte[] dataBytes = v.toByteArray();
                this.writeDataHeaderWithSize(tag, EntityType.BigInteger, dataBytes.length);
                this.write(dataBytes);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeBigDecimal(byte tag, BigDecimal v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.BigDecimal);
            } else {
                byte[] decData = v.unscaledValue().toByteArray();
                byte[] dataBytes = buildBytes(4 + decData.length, bb -> {
                    bb.writeInt32(v.scale());
                    bb.writeBytes(decData);
                });
                this.writeDataHeaderWithSize(tag, EntityType.BigDecimal, dataBytes.length);
                this.write(dataBytes);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeFloat(byte tag, Float v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Float);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Float, 4);
                this.write(buildBytes(4, bb -> bb.writeFloat32(v)));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeDouble(byte tag, Double v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Double);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Double, 8);
                this.write(buildBytes(8, bb -> bb.writeFloat64(v)));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeBytes(byte tag, byte[] v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Bytes);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Bytes, v.length);
                this.write(v);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeBytes(byte tag, byte[] v, int offset, int length) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Bytes);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Bytes, length);
                this.write(v, offset, length);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeString(byte tag, String v, Charset charset) throws IOException {
        writeText(tag, EntityType.String, v, charset);
    }

    public void writeJsonDocument(byte tag, String v, Charset charset) throws IOException {
        writeText(tag, EntityType.JsonDoc, v, charset);
    }

    private void writeText(byte tag, byte type, String v, Charset charset) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, type);
            } else {
                charset = (Charset) ObjectUtils.defaultIfNull(charset, Charset.defaultCharset());
                byte[] nameLenBytes;
                byte[] nameBytes;
                byte[] dataLenBytes;
                byte[] dataBytes;

                if (StandardCharsets.UTF_8.equals(charset)) {
                    nameBytes = UTF8_NAME_BYTES;
                    nameLenBytes = UTF8_NAME_LEN_BYTES;
                } else {
                    nameBytes = charset.name().getBytes(StandardCharsets.US_ASCII);
                    nameLenBytes = lengthBytes(nameBytes.length);
                }

                dataBytes = v.getBytes(charset);
                checkValueBytes(dataBytes.length);
                dataLenBytes = lengthBytes(dataBytes.length);

                long length = nameLenBytes.length + nameBytes.length + dataLenBytes.length + dataBytes.length;
                this.writeDataHeaderWithSize(tag, type, length);

                this.write(nameLenBytes);
                this.write(nameBytes);
                this.write(dataLenBytes);
                this.write(dataBytes);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeLocalDate(byte tag, LocalDate v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Date);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Date, 8);
                this.write(buildBytes(8, bb -> bb.writeInt64(v.toEpochDay())));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeLocalTime(byte tag, LocalTime v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Time);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.Time, 8);
                this.write(buildBytes(8, bb -> bb.writeInt64(v.toNanoOfDay())));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeOffsetTime(byte tag, OffsetTime v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.TimeZ);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.TimeZ, 12);
                this.write(buildBytes(12, bb -> {
                    bb.writeInt64(v.toLocalTime().toNanoOfDay());
                    bb.writeInt32(v.getOffset().getTotalSeconds());
                }));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeLocalDateTime(byte tag, LocalDateTime v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.DateTime);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.DateTime, 16);
                this.write(buildBytes(16, bb -> {
                    bb.writeInt64(v.toLocalDate().toEpochDay());
                    bb.writeInt64(v.toLocalTime().toNanoOfDay());
                }));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeOffsetDateTime(byte tag, OffsetDateTime v) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.DateTimeZ);
            } else {
                this.writeDataHeaderWithSize(tag, EntityType.DateTimeZ, 20);
                this.write(buildBytes(20, bb -> {
                    bb.writeInt64(v.toLocalDate().toEpochDay());
                    bb.writeInt64(v.toLocalTime().toNanoOfDay());
                    bb.writeInt32(v.getOffset().getTotalSeconds());
                }));
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeCodeStatus(byte tag, int code) throws IOException {
        try {
            this.writeDataHeaderWithSize(tag, EntityType.Code, 4);
            this.write(buildBytes(4, bb -> bb.writeInt32(code)));

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    public void writeString(byte tag, Reader v, Charset charset) throws IOException {
        writeText(tag, EntityType.String, v, charset, -1);
    }

    public void writeClob(byte tag, Reader v, long byteLimit) throws IOException {
        writeText(tag, EntityType.String, v, StandardCharsets.UTF_8, byteLimit);
    }

    public void writeJsonDocument(byte tag, Reader v, Charset charset) throws IOException {
        writeText(tag, EntityType.JsonDoc, v, charset, -1);
    }

    private void writeText(byte tag, byte type, Reader v, Charset charset, long byteLimit) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, type);
            } else {
                charset = (Charset) ObjectUtils.defaultIfNull(charset, Charset.defaultCharset());
                byte[] nameBytes;
                byte[] nameLenBytes;
                if (StandardCharsets.UTF_8.equals(charset)) {
                    nameBytes = UTF8_NAME_BYTES;
                    nameLenBytes = UTF8_NAME_LEN_BYTES;
                } else {
                    nameBytes = charset.name().getBytes(StandardCharsets.US_ASCII);
                    nameLenBytes = lengthBytes(nameBytes.length);
                }

                this.writeDataHeaderWithStream(tag, type);
                this.streamValueStart += nameLenBytes.length + nameBytes.length + 9;
                this.write(nameLenBytes);
                this.write(nameBytes);

                long dataLengthPos = this.currentPos;
                this.write(new byte[9]); // reserve 9 bytes for data length.
                if (byteLimit >= 0) {
                    copyClob(tag, v, byteLimit);
                } else if (StandardCharsets.UTF_8.equals(charset)) {
                    copyTextStreamUtf8(v);
                } else {
                    // Closing this writer would close the result file while the current row is still being written.
                    Writer out = new OutputStreamWriter(this, charset);
                    IOUtils.copy(v, out);
                    out.flush();
                }

                long dataLength = this.currentPos - dataLengthPos - 9;
                // Preserve the reserved nine-byte length field; a variable-width prefix would shift the payload.
                byte[] dataLenBytes = buildBytes(9, bb -> {
                    bb.writeByte((byte) 8);
                    bb.writeInt64(dataLength);
                });
                this.setBytes(dataLengthPos, dataLenBytes, 0, dataLenBytes.length);
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }

    // The encoder leaves the first character that does not fit unconsumed, including surrogate pairs.
    private void copyClob(byte tag, Reader reader, long remaining) throws IOException {
        CharsetEncoder encoder = utf8ReportEncoder();
        CharBuffer chars = scratchCharBuffer();
        ByteBuffer bytes = scratchByteBuffer();
        chars.clear();
        boolean eof = false;
        while (!eof) {
            eof = reader.read(chars) == -1;
            chars.flip();
            while (true) {
                bytes.clear();
                boolean lastBuffer = remaining <= bytes.capacity();
                bytes.limit((int) Math.min(bytes.capacity(), remaining));
                CoderResult result = encoder.encode(chars, bytes, eof);
                if (result.isError()) {
                    result.throwException();
                }

                write(bytes.array(), 0, bytes.position());
                remaining -= bytes.position();
                if (result.isUnderflow()) {
                    break;
                }

                if (lastBuffer) {
                    setBytes(lastDataHeadPos + 2, (byte) (tag | ResultDataTag.DATA_CROPPED_TAG));
                    return;
                }
            }
            chars.compact();
        }
    }

    private void copyTextStreamUtf8(Reader reader) throws IOException {
        CharsetEncoder encoder = utf8ReplaceEncoder();
        CharBuffer chars = scratchCharBuffer();
        ByteBuffer bytes = scratchByteBuffer();
        chars.clear();

        boolean eof = false;
        while (!eof) {
            eof = reader.read(chars) == -1;
            chars.flip();
            while (true) {
                bytes.clear();
                CoderResult result = encoder.encode(chars, bytes, eof);
                if (bytes.position() > 0) {
                    write(bytes.array(), 0, bytes.position());
                }
                if (result.isUnderflow()) {
                    break;
                }
                if (result.isError()) {
                    result.throwException();
                }
            }
            chars.compact();
        }

        while (true) {
            bytes.clear();
            CoderResult result = encoder.flush(bytes);
            if (bytes.position() > 0) {
                write(bytes.array(), 0, bytes.position());
            }
            if (result.isUnderflow()) {
                break;
            }
            if (result.isError()) {
                result.throwException();
            }
        }
    }

    private CharBuffer scratchCharBuffer() {
        if (this.streamCharBuffer == null) {
            this.streamCharBuffer = CharBuffer.allocate(4096);
        }

        return this.streamCharBuffer;
    }

    private ByteBuffer scratchByteBuffer() {
        if (this.streamByteBuffer == null) {
            this.streamByteBuffer = ByteBuffer.allocate(8192);
        }

        return this.streamByteBuffer;
    }

    private CharsetEncoder utf8ReportEncoder() {
        if (this.utf8ReportEncoder == null) {
            this.utf8ReportEncoder = StandardCharsets.UTF_8.newEncoder();
        }

        return this.utf8ReportEncoder.reset();
    }

    private CharsetEncoder utf8ReplaceEncoder() {
        if (this.utf8ReplaceEncoder == null) {
            this.utf8ReplaceEncoder = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
        }

        return this.utf8ReplaceEncoder.reset();
    }

    private byte[] scratchBlobCopyBuffer() {
        if (this.blobCopyBuffer == null) {
            this.blobCopyBuffer = new byte[8192];
        }

        return this.blobCopyBuffer;
    }

    public void writeBytes(byte tag, InputStream v) throws IOException {
        writeBlob(tag, v, -1);
    }

    public void writeBlob(byte tag, InputStream v, long byteLimit) throws IOException {
        try {
            if (v == null) {
                this.writeDataHeaderWithNull(tag, EntityType.Bytes);
            } else {
                this.writeDataHeaderWithStream(tag, EntityType.Bytes);
                if (byteLimit < 0) {
                    byte[] buffer = scratchBlobCopyBuffer();
                    int read;
                    while ((read = v.read(buffer)) != -1) {
                        if (read > 0) {
                            this.write(buffer, 0, read);
                        }
                    }
                } else if (IOUtils.copyLarge(v, this, 0, byteLimit) == byteLimit && v.read() != -1) {
                    setBytes(lastDataHeadPos + 2, (byte) (tag | ResultDataTag.DATA_CROPPED_TAG));
                }
            }

            this.finishData();
        } catch (IOException e) {
            this.discardData();
            throw e;
        }
    }
}
