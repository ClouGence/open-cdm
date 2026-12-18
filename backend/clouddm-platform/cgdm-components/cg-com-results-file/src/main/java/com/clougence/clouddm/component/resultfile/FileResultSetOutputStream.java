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

public class FileResultSetOutputStream extends ResultSetOutputStream {

    private final File             fileName;
    private final boolean          append;
    private final long             fileLimit;
    private final RandomAccessFile ioAccessFile;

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
                this.ioAccessFile.seek(this.ioAccessFile.length());
            } else {
                this.ioAccessFile.setLength(0);
            }
            this.initStream(append);
        } catch (IOException e) {
            this.ioAccessFile.close();
            throw e;
        }
    }

    @Override
    protected long initFilePosition() throws IOException {
        return this.ioAccessFile.getFilePointer();
    }

    @Override
    protected void setBytes(long offset, byte b) throws IOException {
        this.setBytes(offset, new byte[] { b }, 0, 1);
    }

    @Override
    protected void setBytes(long offset, byte[] b, int off, int length) throws IOException {
        if (offset + length > this.fileLimit) {
            long overflowSize = offset + length - this.fileLimit;
            throw new ResultSetOverflowException("Result cache size exceeds limit of " + this.fileLimit + " bytes", overflowSize);
        }

        if (this.ioAccessFile.getFilePointer() != offset) {
            this.ioAccessFile.seek(offset);
        }

        this.ioAccessFile.write(b, off, length);
    }

    @Override
    protected void setLength(long length) throws IOException {
        if (isFileOnly() && length > fileLimit) {
            throw new ResultSetOverflowException("Result cache size exceeds limit of " + fileLimit + " bytes", length - fileLimit);
        }
        this.ioAccessFile.setLength(length);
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
        this.ioAccessFile.getFD().sync();
    }
}
