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

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.util.Arrays;

public class FileResultSetOutputStream extends ResultSetOutputStream {

    private static final int       WRITE_BUFFER_SIZE = 64 * 1024;

    private final File             fileName;
    private final boolean          append;
    private final long             fileLimit;
    private final RandomAccessFile ioAccessFile;
    private final byte[]           writeBuffer       = new byte[WRITE_BUFFER_SIZE];
    private final byte[]           singleByte        = new byte[1];
    private long                   bufStart;
    private int                    bufLen;
    private long                   logicalLength;
    private long                   physicalLength;
    private long                   filePointer;

    public FileResultSetOutputStream(File file, boolean append) throws IOException{
        this(file, append, null, Long.MAX_VALUE, Long.MAX_VALUE);
    }

    public FileResultSetOutputStream(File file, boolean append, ByteOrder order) throws IOException{
        this(file, append, order, Long.MAX_VALUE, Long.MAX_VALUE);
    }

    public FileResultSetOutputStream(File file, boolean append, ByteOrder order, long fileLimit, long dataLimit) throws IOException{
        super(order);
        this.fileName = file;
        this.append = append;
        this.fileLimit = fileLimit;

        if (!this.fileName.exists()) {
            this.fileName.createNewFile();
        }
        this.ioAccessFile = new RandomAccessFile(this.fileName, "rw");
        try {
            if (this.append) {
                long length = this.ioAccessFile.length();
                this.ioAccessFile.seek(length);
                this.filePointer = length;
                this.physicalLength = length;
                this.logicalLength = length;
                this.bufStart = length;
            } else {
                this.ioAccessFile.setLength(0);
                this.ioAccessFile.seek(0);
                this.filePointer = 0;
                this.physicalLength = 0;
                this.logicalLength = 0;
                this.bufStart = 0;
            }
            this.bufLen = 0;
            this.initStream(append);
        } catch (IOException e) {
            this.ioAccessFile.close();
            throw e;
        }
    }

    @Override
    protected long initFilePosition() {
        return this.logicalLength;
    }

    @Override
    protected void setBytes(long offset, byte b) throws IOException {
        if (offset + 1 > this.fileLimit) {
            long overflowSize = offset + 1 - this.fileLimit;
            throw new ResultSetOverflowException("Result cache size exceeds limit of " + this.fileLimit + " bytes", overflowSize);
        }

        if (this.bufLen > 0 && offset >= this.bufStart && offset < this.bufStart + this.bufLen) {
            this.writeBuffer[(int) (offset - this.bufStart)] = b;
            return;
        }

        if (this.bufLen > 0 && offset == this.bufStart + this.bufLen && this.bufLen < WRITE_BUFFER_SIZE) {
            this.writeBuffer[this.bufLen++] = b;
            if (offset + 1 > this.logicalLength) {
                this.logicalLength = offset + 1;
            }
            return;
        }

        this.singleByte[0] = b;
        this.setBytes(offset, this.singleByte, 0, 1);
    }

    @Override
    protected void setBytes(long offset, byte[] b, int off, int length) throws IOException {
        if (offset + length > this.fileLimit) {
            long overflowSize = offset + length - this.fileLimit;
            throw new ResultSetOverflowException("Result cache size exceeds limit of " + this.fileLimit + " bytes", overflowSize);
        }

        if (length == 0) {
            return;
        }

        // Fast path: write or back-patch within the active contiguous buffer window.
        if (this.bufLen == 0) {
            if (length < WRITE_BUFFER_SIZE) {
                this.bufStart = offset;
                System.arraycopy(b, off, this.writeBuffer, 0, length);
                this.bufLen = length;
            } else {
                writeDirect(offset, b, off, length);
                this.bufStart = offset + length;
            }

            if (offset + length > this.logicalLength) {
                this.logicalLength = offset + length;
            }

            return;
        }

        if (offset >= this.bufStart && offset <= this.bufStart + this.bufLen && (offset - this.bufStart) + length <= WRITE_BUFFER_SIZE) {
            int rel = (int) (offset - this.bufStart);
            System.arraycopy(b, off, this.writeBuffer, rel, length);
            int end = rel + length;
            if (end > this.bufLen) {
                this.bufLen = end;
            }

            if (offset + length > this.logicalLength) {
                this.logicalLength = offset + length;
            }

            return;
        }

        // Back-patch strictly before the buffered window without disturbing sequential buffering.
        if (offset + length <= this.bufStart) {
            writeDirect(offset, b, off, length);
            if (offset + length > this.logicalLength) {
                this.logicalLength = offset + length;
            }

            return;
        }

        // Flush on buffer overflow, straddling back-patch, or forward jump.
        flushBuffer();
        if (offset + length <= this.physicalLength || length >= WRITE_BUFFER_SIZE) {
            writeDirect(offset, b, off, length);
            if (offset + length > this.logicalLength) {
                this.logicalLength = offset + length;
            }
            this.bufStart = this.logicalLength;
            this.bufLen = 0;
        } else {
            this.bufStart = offset;
            System.arraycopy(b, off, this.writeBuffer, 0, length);
            this.bufLen = length;
            if (offset + length > this.logicalLength) {
                this.logicalLength = offset + length;
            }
        }
    }

    @Override
    protected void setLength(long length) throws IOException {
        if (isFileOnly() && length > this.fileLimit) {
            throw new ResultSetOverflowException("Result cache size exceeds limit of " + this.fileLimit + " bytes", length - this.fileLimit);
        }
        if (length == this.logicalLength) {
            return;
        }

        if (length > this.logicalLength) {
            // Buffer small forward reservations (file header / 17-byte row headers) in memory to avoid per-row ftruncate.
            if (this.bufLen > 0 && this.logicalLength == this.bufStart + this.bufLen && length - this.bufStart <= WRITE_BUFFER_SIZE) {
                int newBufLen = (int) (length - this.bufStart);
                Arrays.fill(this.writeBuffer, this.bufLen, newBufLen, (byte) 0);
                this.bufLen = newBufLen;
                this.logicalLength = length;
                return;
            }

            flushBuffer();
            if (this.physicalLength < this.logicalLength) {
                this.ioAccessFile.setLength(this.logicalLength);
                this.physicalLength = this.logicalLength;
                this.filePointer = this.ioAccessFile.getFilePointer();
            }
            long delta = length - this.logicalLength;
            if (delta <= WRITE_BUFFER_SIZE) {
                this.bufStart = this.logicalLength;
                Arrays.fill(this.writeBuffer, 0, (int) delta, (byte) 0);
                this.bufLen = (int) delta;
            } else {
                this.ioAccessFile.setLength(length);
                this.physicalLength = length;
                this.filePointer = this.ioAccessFile.getFilePointer();
                this.bufStart = length;
                this.bufLen = 0;
            }
            this.logicalLength = length;
            return;
        }

        // Truncate buffered data and underlying file if already flushed beyond the target length.
        if (this.bufLen > 0) {
            if (length <= this.bufStart) {
                this.bufLen = 0;
                this.bufStart = length;
            } else if (length < this.bufStart + this.bufLen) {
                this.bufLen = (int) (length - this.bufStart);
            }
        }
        if (this.physicalLength > length) {
            this.ioAccessFile.setLength(length);
            this.physicalLength = length;
            this.filePointer = this.ioAccessFile.getFilePointer();
        }
        this.logicalLength = length;
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            this.ioAccessFile.close();
        }
    }

    @Override
    public void flush() throws IOException {
        if (writingFileValue()) {
            return;
        }

        super.flush();
        flushBuffer();
        if (this.physicalLength != this.logicalLength) {
            this.ioAccessFile.setLength(this.logicalLength);
            this.physicalLength = this.logicalLength;
            this.filePointer = this.ioAccessFile.getFilePointer();
        }

        this.ioAccessFile.getFD().sync();
    }

    private void flushBuffer() throws IOException {
        if (this.bufLen > 0) {
            writeDirect(this.bufStart, this.writeBuffer, 0, this.bufLen);
            this.bufStart += this.bufLen;
            this.bufLen = 0;
        }
    }

    private void writeDirect(long offset, byte[] b, int off, int length) throws IOException {
        if (this.filePointer != offset) {
            this.ioAccessFile.seek(offset);
            this.filePointer = offset;
        }
        this.ioAccessFile.write(b, off, length);
        this.filePointer = offset + length;
        if (this.filePointer > this.physicalLength) {
            this.physicalLength = this.filePointer;
        }
    }
}
