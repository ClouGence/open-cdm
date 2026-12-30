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
package com.clougence.clouddm.component.dataimport.reader.xlsx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.commons.io.input.BoundedInputStream;
import org.dhatim.fastexcel.reader.CellAddress;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;

/** Checks untrusted uploads before FastExcel allocates row buffers and shared strings. */
public class XlsxUploadValidator {
    private static final long MAX_EXPANDED       = 128L * 1024 * 1024;

    private static final int  MAX_SHARED_STRINGS = 250000;

    private static final int  MAX_SHARED_CHARS   = 16 * 1024 * 1024;

    private XlsxUploadValidator(){
    }

    public static void validate(Path file) throws IOException {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty("jdk.xml.maxElementDepth", "64");
        try (ZipFile zip = new ZipFile(file.toFile())) {
            if (zip.size() > 1024) {
                throw invalid();
            }

            Set<String> names = new HashSet<>();
            long remaining = MAX_EXPANDED;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().toLowerCase(Locale.ROOT);
                boolean unsafe = name.contains("..") || name.contains("\\") || name.startsWith("/");
                boolean unsupported = name.endsWith(".bin") || name.contains("externallinks/");
                if (unsafe || unsupported || !names.add(name)) {
                    throw invalid();
                }

                if (entry.getSize() < 0 || entry.getSize() > remaining) {
                    throw invalid();
                }

                remaining -= entry.getSize();
                if (name.endsWith(".xml") || name.endsWith(".rels")) {
                    checkEntry(zip, entry, factory);
                }
            }
        } catch (XMLStreamException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static void checkEntry(ZipFile zip, ZipEntry entry, XMLInputFactory factory) throws IOException, XMLStreamException {
        try (BoundedInputStream input = BoundedInputStream.builder().setInputStream(zip.getInputStream(entry)).setMaxCount(entry.getSize() + 1).get()) {
            XMLStreamReader xml = factory.createXMLStreamReader(input);
            try {
                checkXml(xml);
            } finally {
                xml.close();
            }

            if (input.getCount() > entry.getSize()) {
                throw invalid();
            }
        }
    }

    private static void checkXml(XMLStreamReader xml) throws XMLStreamException, DataImportException {
        boolean sharedCell = false;
        int strings = 0;
        int characters = 0;
        while (xml.hasNext()) {
            int event = xml.next();
            if (strings > 0 && xml.isCharacters()) {
                characters += xml.getTextLength();
            }

            if (characters > MAX_SHARED_CHARS) {
                throw invalid();
            }

            if (event != XMLStreamReader.START_ELEMENT) {
                continue;
            }

            String tag = xml.getLocalName();
            if ("c".equals(tag)) {
                checkAddress(xml.getAttributeValue(null, "r"));
                sharedCell = "s".equals(xml.getAttributeValue(null, "t"));
            } else if ("si".equals(tag) && ++strings > MAX_SHARED_STRINGS) {
                throw invalid();
            } else if (unsupported(xml, tag, sharedCell)) {
                throw invalid();
            }
        }
    }

    private static boolean unsupported(XMLStreamReader xml, String tag, boolean sharedCell) {
        return switch (tag) {
            case "Relationship" -> "External".equalsIgnoreCase(xml.getAttributeValue(null, "TargetMode"));
            case "Override" -> Objects.toString(xml.getAttributeValue(null, "ContentType"), "").contains("macroEnabled");
            // FastExcel skips formulas when the cached value is a shared string.
            case "f" -> sharedCell;
            default -> false;
        };
    }

    private static void checkAddress(String ref) throws DataImportException {
        if (ref == null || ref.length() > 10 || new CellAddress(ref).getColumn() >= 16384) {
            throw invalid();
        }
    }

    private static DataImportException invalid() {
        return new DataImportException(ImportErrorCode.WORKBOOK, 0, 0);
    }
}
