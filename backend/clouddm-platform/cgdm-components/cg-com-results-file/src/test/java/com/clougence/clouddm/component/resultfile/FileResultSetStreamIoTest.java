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

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;

public class FileResultSetStreamIoTest {

    @Test
    public void roundTripsMixedTypesAndBufferStraddlingHeaders() throws Exception {
        Path file = Files.createTempFile("buffered-result-roundtrip", ".dat");
        try {
            byte[] largeBlob = new byte[140 * 1024];
            for (int i = 0; i < largeBlob.length; i++) {
                largeBlob[i] = (byte) (i * 31);
            }
            String splitSurrogate = "x".repeat(4095) + "😀" + "tail";

            // Choose row payloads that cross the 64 KiB write/read buffer boundary repeatedly,
            // including row headers and streaming length fields straddling the boundary.
            int rows = 1600;
            try (FileResultSetOutputStream out = new FileResultSetOutputStream(file.toFile(), false)) {
                for (int i = 0; i < rows; i++) {
                    out.newRow();
                    out.writeInteger((byte) 0, i);
                    out.writeLong((byte) 0, i % 7 == 0 ? null : i * 1000L);
                    out.writeBigDecimal((byte) 0, new BigDecimal(i + ".25"));
                    out.writeString((byte) 0, "row-" + i + "-" + "a".repeat(i % 29), StandardCharsets.UTF_8);
                    out.writeString((byte) 0, new StringReader(i == 5 ? splitSurrogate : (i == 6 ? "" : "stream-" + i)), StandardCharsets.UTF_8);
                    out.writeLocalDate((byte) 0, LocalDate.of(2026, 12, 22));
                    out.writeLocalDateTime((byte) 0, LocalDateTime.of(2026, 12, 22, 12, 30, i % 60));
                    if (i == 10) {
                        out.writeBytes((byte) 0, new ByteArrayInputStream(largeBlob));
                    } else {
                        out.writeBytes((byte) 0, new byte[] { (byte) i, (byte) (i + 1) });
                    }
                    out.closeRow();
                }
            }

            try (FileResultSetInputStream in = new FileResultSetInputStream(file.toFile())) {
                assertEquals(rows, in.getRowCount());
                for (int i = 0; i < rows; i++) {
                    assertTrue("Missing row " + i, in.nextRow());
                    assertEquals(Integer.valueOf(i), in.readInteger());
                    assertEquals(i % 7 == 0 ? null : Long.valueOf(i * 1000L), in.readLong());
                    assertEquals(new BigDecimal(i + ".25"), in.readBigDecimal());
                    assertEquals("row-" + i + "-" + "a".repeat(i % 29), in.readString());
                    String expectedStream = i == 5 ? splitSurrogate : (i == 6 ? "" : "stream-" + i);
                    assertEquals(expectedStream, in.readString());
                    assertEquals(LocalDate.of(2026, 12, 22), in.readLocalDate());
                    assertEquals(LocalDateTime.of(2026, 12, 22, 12, 30, i % 60), in.readLocalDateTime());
                    byte[] actualBlob = in.readBytes();
                    if (i == 10) {
                        assertArrayEquals(largeBlob, actualBlob);
                    } else {
                        assertArrayEquals(new byte[] { (byte) i, (byte) (i + 1) }, actualBlob);
                    }
                }
                assertFalse(in.nextRow());
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void discardRowTruncatesBothInMemoryAndFlushedSpillData() throws Exception {
        Path file = Files.createTempFile("buffered-result-discard", ".dat");
        try {
            byte[] spillChunk = new byte[90 * 1024];
            Arrays.fill(spillChunk, (byte) 0x5A);

            try (FileResultSetOutputStream out = new FileResultSetOutputStream(file.toFile(), false)) {
                out.newRow();
                out.writeString((byte) 0, "committed-1", StandardCharsets.UTF_8);
                out.closeRow();

                // Discard a small row still entirely inside the memory buffer.
                out.newRow();
                out.writeString((byte) 0, "discarded-in-buffer", StandardCharsets.UTF_8);
                out.discardRow();

                // Discard a large row that spills past the 64 KiB write buffer onto disk.
                out.newRow();
                out.writeBytes((byte) 0, new ByteArrayInputStream(spillChunk));
                out.discardRow();

                out.newRow();
                out.writeString((byte) 0, "committed-2", StandardCharsets.UTF_8);
                out.closeRow();
            }

            assertTrue("File should be truncated after discarding spilled row", Files.size(file) < 1024);
            try (FileResultSetInputStream in = new FileResultSetInputStream(file.toFile())) {
                assertEquals(2, in.getRowCount());
                assertTrue(in.nextRow());
                assertEquals("committed-1", in.readString());
                assertTrue(in.nextRow());
                assertEquals("committed-2", in.readString());
                assertFalse(in.nextRow());
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void enforcesFileLimitAndSupportsAppendAndCroppedClobBlob() throws Exception {
        Path file = Files.createTempFile("buffered-result-limit", ".dat");
        try {
            ReaderOptions options = new ReaderOptions();
            options.setColumnBytesLimit(128 * 1024);

            // Write a cropped LOB > 64 KiB so the crop tag back-patch hits disk before bufStart.
            byte[] bigBlob = new byte[100 * 1024];
            Arrays.fill(bigBlob, (byte) 7);
            try (FileResultSetOutputStream out = new FileResultSetOutputStream(file.toFile(), false, ByteOrder.BIG_ENDIAN, 256 * 1024, 128 * 1024)) {
                out.setFileOptions(options);
                out.newRow();
                out.writeBlob((byte) 0, new ByteArrayInputStream(bigBlob), 80 * 1024);
                out.closeRow();
            }

            try (FileResultSetInputStream in = new FileResultSetInputStream(file.toFile())) {
                assertEquals(1, in.getRowCount());
                assertTrue(in.nextRow());
                byte[] read = in.readBytes();
                assertEquals(80 * 1024, read.length);
                assertTrue(ResultDataTag.DATA_CROPPED_TAG == (in.getDataHeader().getTag() & ResultDataTag.DATA_CROPPED_TAG));
            }

            // Verify fileLimit overflow still reports exact overflow bytes and preserves committed rows.
            try (FileResultSetOutputStream out = new FileResultSetOutputStream(file.toFile(), false, ByteOrder.BIG_ENDIAN, 128, 128)) {
                out.setFileOptions(options);
                out.newRow();
                out.writeInteger((byte) 0, 42);
                out.closeRow();

                out.newRow();
                try {
                    out.writeBytes((byte) 0, new byte[200]);
                    fail("Expected ResultSetOverflowException");
                } catch (ResultSetOverflowException e) {
                    assertTrue(e.getOverflowSize() > 0);
                    out.discardRow();
                }
            }

            try (FileResultSetInputStream in = new FileResultSetInputStream(file.toFile())) {
                assertEquals(1, in.getRowCount());
                assertTrue(in.nextRow());
                assertEquals(Integer.valueOf(42), in.readInteger());
                assertFalse(in.nextRow());
            }

            // Verify append mode preserves existing prefix and appends new rows cleanly.
            Path appendFile = Files.createTempFile("buffered-result-append", ".dat");
            try {
                try (FileResultSetOutputStream out = new FileResultSetOutputStream(appendFile.toFile(), false)) {
                    out.newRow();
                    out.writeString((byte) 0, "first", StandardCharsets.UTF_8);
                    out.closeRow();
                }
                long firstSize = Files.size(appendFile);
                try (FileResultSetOutputStream out = new FileResultSetOutputStream(appendFile.toFile(), true)) {
                    assertEquals(firstSize, out.position());
                    out.newRow();
                    out.writeString((byte) 0, "second", StandardCharsets.UTF_8);
                    out.closeRow();
                }
                assertTrue(Files.size(appendFile) > firstSize);
            } finally {
                Files.deleteIfExists(appendFile);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void handles350kRowsQuicklyWithBufferedWriteAndRead() throws Exception {
        Path file = Files.createTempFile("buffered-result-350k", ".dat");
        int totalRows = 350_000;
        try {
            long writeStart = System.nanoTime();
            try (FileResultSetOutputStream out = new FileResultSetOutputStream(file.toFile(), false)) {
                for (int i = 0; i < totalRows; i++) {
                    out.newRow();
                    out.writeInteger((byte) 0, i);
                    out.writeLong((byte) 0, 1_000_000L + i);
                    out.writeString((byte) 0, new StringReader("user_name_" + i), StandardCharsets.UTF_8);
                    out.writeString((byte) 0, new StringReader("status_active"), StandardCharsets.UTF_8);
                    out.writeBigDecimal((byte) 0, BigDecimal.valueOf(i, 2));
                    out.writeLocalDateTime((byte) 0, LocalDateTime.of(2026, 12, 22, 12, 0, i % 60));
                    out.closeRow();
                }
            }
            long writeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - writeStart);

            long readStart = System.nanoTime();
            long readCount = 0;
            try (FileResultSetInputStream in = new FileResultSetInputStream(file.toFile())) {
                assertEquals(totalRows, in.getRowCount());
                while (in.nextRow()) {
                    assertEquals(Integer.valueOf((int) readCount), in.readInteger());
                    in.readLong();
                    in.readString();
                    in.readString();
                    in.readBigDecimal();
                    in.readLocalDateTime();
                    readCount++;
                }
            }
            long readMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - readStart);

            assertEquals(totalRows, readCount);
            // Unbuffered RandomAccessFile + per-cell ftruncate previously took minutes for 350k rows.
            assertTrue("Expected fast buffered write+read for 350k rows, took write=" + writeMs + "ms read=" + readMs + "ms", writeMs + readMs < 30_000L);
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
