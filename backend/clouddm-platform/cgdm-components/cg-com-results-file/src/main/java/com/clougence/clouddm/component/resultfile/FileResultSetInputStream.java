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

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;

public class FileResultSetInputStream extends ResultSetInputStream {

    private static final int       READ_BUFFER_SIZE = 64 * 1024;

    private final File             fileName;
    private final RandomAccessFile ioAccessFile;
    private final long             cachedFileLength;
    private final byte[]           readBuffer       = new byte[READ_BUFFER_SIZE];
    private long                   bufStart;
    private int                    bufLen;
    private long                   filePointer;

    public FileResultSetInputStream(File file) throws IOException{
        this(file, null);
    }

    public FileResultSetInputStream(File file, ByteOrder order) throws IOException{
        super(order);
        this.fileName = file;

        if (!this.fileName.exists()) {
            throw new IOException("file not exists: " + this.fileName.getAbsolutePath());
        }

        this.ioAccessFile = new RandomAccessFile(this.fileName, "r");
        try {
            this.cachedFileLength = this.ioAccessFile.length();
            this.filePointer = 0;
            this.bufStart = 0;
            this.bufLen = 0;
            this.initStream();
        } catch (IOException | RuntimeException e) {
            this.ioAccessFile.close();
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            this.ioAccessFile.close();
        }
    }

    public File getFileName() { return this.fileName; }

    @Override
    protected long initFilePosition() {
        return this.filePointer;
    }

    @Override
    protected long fileLength() {
        return this.cachedFileLength;
    }

    @Override
    protected int getByte(long offset) throws IOException {
        if (offset < 0 || offset >= this.cachedFileLength) {
            throw new EOFException();
        }

        if (this.bufLen == 0 || offset < this.bufStart || offset >= this.bufStart + this.bufLen) {
            fillBuffer(offset);
            if (this.bufLen <= 0) {
                throw new EOFException();
            }
        }

        return this.readBuffer[(int) (offset - this.bufStart)];
    }

    @Override
    protected int getBytes(long offset, byte[] b, int off, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (offset < 0 || offset >= this.cachedFileLength) {
            return -1;
        }

        int toRead = (int) Math.min(length, this.cachedFileLength - offset);
        int totalRead = 0;
        long curOffset = offset;
        int curOff = off;

        while (totalRead < toRead) {
            int remaining = toRead - totalRead;
            if (this.bufLen > 0 && curOffset >= this.bufStart && curOffset < this.bufStart + this.bufLen) {
                int rel = (int) (curOffset - this.bufStart);
                int available = Math.min(remaining, this.bufLen - rel);
                System.arraycopy(this.readBuffer, rel, b, curOff, available);
                totalRead += available;
                curOffset += available;
                curOff += available;
            } else if (remaining >= READ_BUFFER_SIZE) {
                seekFile(curOffset);
                int read = this.ioAccessFile.read(b, curOff, remaining);
                if (read <= 0) {
                    break;
                }
                this.filePointer = curOffset + read;
                totalRead += read;
                curOffset += read;
                curOff += read;
            } else {
                fillBuffer(curOffset);
                if (this.bufLen <= 0) {
                    break;
                }
            }
        }

        return totalRead == 0 ? -1 : totalRead;
    }

    private void fillBuffer(long offset) throws IOException {
        seekFile(offset);
        int read = this.ioAccessFile.read(this.readBuffer, 0, READ_BUFFER_SIZE);
        this.bufStart = offset;
        if (read <= 0) {
            this.bufLen = 0;
        } else {
            this.bufLen = read;
            this.filePointer = offset + read;
        }
    }

    private void seekFile(long offset) throws IOException {
        if (this.filePointer != offset) {
            this.ioAccessFile.seek(offset);
            this.filePointer = offset;
        }
    }
}
