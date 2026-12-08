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
package com.clougence.clouddm.console.web.component.dsconfig.impl;

import com.clougence.drivers.DriverFile;
import com.clougence.drivers.DriverVersion;
import com.clougence.drivers.def.ResDef;
import com.clougence.clouddm.api.sidecar.session.drivers.DriversRService;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

public class DmDriverDownloadTaskTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void resolveTransferFiles_shouldIncludeFilesIndex() throws Exception {
        File versionDir = this.temporaryFolder.newFolder("MySQL Connector J", "8.0.33");
        File driverJar = new File(versionDir, "mysql-connector-j-8.0.33.jar");
        File filesIndex = new File(versionDir, "files.idx");
        Files.writeString(driverJar.toPath(), "jar");
        Files.writeString(filesIndex.toPath(), "relative 1 mysql-connector-j-8.0.33.jar");

        DriverFile driverFile = new DriverFile();
        driverFile.setAbsolutePath(driverJar.getAbsolutePath());
        driverFile.setRelativePath(driverJar.getName());
        driverFile.setPrepared(true);

        DmDriverDownloadTask task = new DmDriverDownloadTask("uid", 1L, "MySQL Connector J", "8.0.33", null, null);
        List<DriverFile> transferFiles = task.resolveTransferFiles(new TestDriverVersion(versionDir, List.of(driverFile)));

        assertEquals(2, transferFiles.size());
        assertTrue(transferFiles.stream().anyMatch(file -> driverJar.getName().equals(file.getRelativePath())));
        assertTrue(transferFiles.stream().anyMatch(file -> "files.idx".equals(file.getRelativePath()) && file.isPrepared()));
    }

    @Test
    public void validateDriverFiles_shouldRejectCorruptedArchive() throws Exception {
        File versionDir = this.temporaryFolder.newFolder("Kafka", "4.1.2");
        File driverJar = new File(versionDir, "kafka-clients-4.1.2.jar");
        Files.writeString(driverJar.toPath(), "not a jar", StandardCharsets.UTF_8);

        DriverFile driverFile = new DriverFile();
        driverFile.setAbsolutePath(driverJar.getAbsolutePath());
        driverFile.setRelativePath(driverJar.getName());
        driverFile.setPrepared(true);

        try {
            DmDriverDownloadTask.validateDriverFiles(List.of(driverFile));
            throw new AssertionError("Expected corrupted archive rejection");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().startsWith("corrupted driver archive: "));
        }
    }

    @Test
    public void validateDriverFiles_shouldAcceptValidArchive() throws Exception {
        File versionDir = this.temporaryFolder.newFolder("Kafka", "4.1.2");
        File driverJar = new File(versionDir, "kafka-clients-4.1.2.jar");
        writeJar(driverJar);

        DriverFile driverFile = new DriverFile();
        driverFile.setAbsolutePath(driverJar.getAbsolutePath());
        driverFile.setRelativePath(driverJar.getName());
        driverFile.setPrepared(true);

        DmDriverDownloadTask.validateDriverFiles(List.of(driverFile));
    }

    @Test
    public void syncFileToWorkers_shouldFailWhenWorkerTransferJarFails() throws Exception {
        this.assertWorkerTransferFailure("kafka-clients-4.1.2.jar", true);
    }

    @Test
    public void syncFileToWorkers_shouldFailWhenNonArchiveTransferFails() throws Exception {
        this.assertWorkerTransferFailure("files.idx", false);
    }

    private static class TestDriverVersion implements DriverVersion {

        private final File             versionDir;
        private final List<DriverFile> files;
        private boolean                prepared;

        private TestDriverVersion(File versionDir, List<DriverFile> files){
            this.versionDir = versionDir;
            this.files = new ArrayList<>(files);
        }

        @Override
        public String getFamilyName() { return "family"; }

        @Override
        public String getVersion() { return "version"; }

        @Override
        public File getAbsoluteDir() { return this.versionDir; }

        @Override
        public File getRelativeDir() { return this.versionDir; }

        @Override
        public long getTimestamp() { return 0; }

        @Override
        public String getDsFactory() { return null; }

        @Override
        public boolean isDefault() { return false; }

        @Override
        public boolean isPrepared() { return this.prepared; }

        @Override
        public void setPrepared(boolean prepared) { this.prepared = prepared; }

        @Override
        public List<ResDef> getResources() { return List.of(); }

        @Override
        public void addResource(ResDef resource) {
        }

        @Override
        public List<DriverFile> getFiles() { return this.files; }

        @Override
        public void deleteFiles() {
        }
    }

    private static void writeJar(File jarFile) throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jarFile.toPath()))) {
            output.putNextEntry(new JarEntry("META-INF/Manifest"));
            output.write("Manifest-Version: 1.0".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }

    private void assertWorkerTransferFailure(String fileName, boolean archive) throws IOException {
        File versionDir = this.temporaryFolder.newFolder();
        File sourceFile = new File(versionDir, fileName);
        if (archive) {
            writeJar(sourceFile);
        } else {
            Files.writeString(sourceFile.toPath(), "relative 1 kafka-clients-4.1.2.jar", StandardCharsets.UTF_8);
        }

        DriverFile driverFile = new DriverFile();
        driverFile.setAbsolutePath(sourceFile.getAbsolutePath());
        driverFile.setRelativePath(fileName);
        driverFile.setPrepared(true);

        DriversRService driversRService = mock(DriversRService.class);
        doThrow(new IllegalStateException("transfer failed")).when(driversRService).transferDriverResource(any(), anyString(), anyString(), anyString(), anyLong(), any());
        DmDriverDownloadTask task = new DmDriverDownloadTask("uid", 1L, "Kafka", "4.1.2", null, driversRService);

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerIp("127.0.0.1");
        worker.setWorkerSeqNumber("wsn-1");

        try {
            task.syncFileToWorkers(List.of(worker), driverFile, 1, 1);
            throw new AssertionError("Expected worker transfer failure");
        } catch (IllegalStateException e) {
            assertEquals("sync driver resource file failed: " + fileName + ", workerIp=127.0.0.1, workerWsn=wsn-1", e.getMessage());
        }
    }
}
