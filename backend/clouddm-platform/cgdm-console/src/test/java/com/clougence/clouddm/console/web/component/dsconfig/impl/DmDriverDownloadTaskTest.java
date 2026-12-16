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

import com.clougence.clouddm.api.sidecar.session.drivers.DriversRService;
import com.clougence.clouddm.api.sidecar.session.drivers.DsDriverRes;
import com.clougence.clouddm.api.sidecar.session.drivers.DsDriverVer;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysWorkerMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.drivers.DriverFile;
import com.clougence.drivers.DriverVersion;
import com.clougence.drivers.def.ResDef;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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
    public void resolveTransferFiles_shouldRejectUnpreparedRequiredFile() throws Exception {
        File versionDir = this.temporaryFolder.newFolder("MySQL Connector J", "8.0.33");
        File presentJar = new File(versionDir, "present.jar");
        File missingJar = new File(versionDir, "missing.jar");
        Files.writeString(presentJar.toPath(), "present");
        Files.write(missingJar.toPath(), new byte[0]);
        Files.write(new File(versionDir, "files.idx").toPath(), Collections.singletonList("relative 1 missing.jar"), StandardCharsets.UTF_8);

        DriverFile presentFile = buildDriverFile(presentJar, presentJar.getName(), true);
        DriverFile missingFile = buildDriverFile(missingJar, missingJar.getName(), false);

        DmDriverDownloadTask task = new DmDriverDownloadTask("uid", 1L, "MySQL Connector J", "8.0.33", null, null);
        try {
            task.resolveTransferFiles(new TestDriverVersion(versionDir, List.of(presentFile, missingFile)));
            throw new AssertionError("Expected unprepared required file rejection");
        } catch (IllegalStateException e) {
            assertEquals("driver resource file not ready: missing.jar", e.getMessage());
        }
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
    public void validateDriverFiles_shouldRejectArchiveWithCorruptEntryData() throws Exception {
        File versionDir = this.temporaryFolder.newFolder("Kafka", "4.1.2");
        File driverJar = new File(versionDir, "kafka-clients-4.1.2.jar");
        writeJarWithCorruptEntry(driverJar);

        DriverFile driverFile = buildDriverFile(driverJar, driverJar.getName(), true);

        try {
            DmDriverDownloadTask.validateDriverFiles(List.of(driverFile));
            throw new AssertionError("Expected corrupt archive entry rejection");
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
        assertWorkerTransferFailure("kafka-clients-4.1.2.jar", true);
    }

    @Test
    public void syncFileToWorkers_shouldFailWhenNonArchiveTransferFails() throws Exception {
        assertWorkerTransferFailure("files.idx", false);
    }

    @Test
    public void syncFilesToWorkers_shouldContinueOtherWorkersWhenFirstTransferFails() throws Exception {
        List<DriverFile> transferFiles = List
            .of(buildDriverFile(writeFile("driver.jar", "driver"), "driver.jar", true), buildDriverFile(writeFile("files.idx", "relative 1 driver.jar"), "files.idx", true));

        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workerMapper = mock(DmSysWorkerMapper.class);
        DriversRService driversRService = mock(DriversRService.class);
        when(systemDal.workerMapper()).thenReturn(workerMapper);
        when(workerMapper.queryConnectedByClusterId(1L)).thenReturn(List.of(buildWorker("127.0.0.1", "wsn-1"), buildWorker("127.0.0.2", "wsn-2")));
        when(driversRService.refreshDriverVersion(any(), anyString(), anyString())).thenReturn(unpreparedVersion());
        when(driversRService.beginDriverResourceStage(any(), anyString(), anyString())).thenReturn("stage-1", "stage-2", "stage-3");
        doThrow(new IllegalStateException("first worker transfer failed")).when(driversRService)
            .transferDriverResource(any(), anyString(), anyString(), eq("stage-1"), anyString(), anyLong(), any());
        doNothing().when(driversRService).transferDriverResource(any(), anyString(), anyString(), eq("stage-2"), anyString(), anyLong(), any());

        DmDriverDownloadTask task = new DmDriverDownloadTask("uid", 1L, "Kafka", "4.1.2", systemDal, driversRService);
        try {
            task.syncFilesToWorkers(transferFiles, transferFiles.size());
            throw new AssertionError("Expected aggregate sync failure");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("127.0.0.1/wsn-1"));
        }

        verify(driversRService, times(1)).commitDriverResourceStage(any(), anyString(), anyString(), eq("stage-2"), anyList());
        verify(driversRService).abortDriverResourceStage(any(), anyString(), anyString(), eq("stage-1"));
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
        doThrow(new IllegalStateException("transfer failed")).when(driversRService)
            .transferDriverResource(any(), anyString(), anyString(), anyString(), anyString(), anyLong(), any());
        DmDriverDownloadTask task = new DmDriverDownloadTask("uid", 1L, "Kafka", "4.1.2", null, driversRService);

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerIp("127.0.0.1");
        worker.setWorkerSeqNumber("wsn-1");

        try {
            task.syncFileToWorkers(List.of(worker), driverFile, 1, 1, "stage-1");
            throw new AssertionError("Expected worker transfer failure");
        } catch (IllegalStateException e) {
            assertEquals("sync driver resource file failed: " + fileName + ", workerIp=127.0.0.1, workerWsn=wsn-1", e.getMessage());
        }
    }

    private File writeFile(String fileName, String content) throws IOException {
        File file = new File(this.temporaryFolder.newFolder(), fileName);
        Files.writeString(file.toPath(), content);
        return file;
    }

    private DriverFile buildDriverFile(File file, String relativePath, boolean prepared) {
        DriverFile driverFile = new DriverFile();
        driverFile.setAbsolutePath(file.getAbsolutePath());
        driverFile.setRelativePath(relativePath);
        driverFile.setPrepared(prepared);
        return driverFile;
    }

    private DmSysWorkerDO buildWorker(String ip, String wsn) {
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerIp(ip);
        worker.setWorkerSeqNumber(wsn);
        return worker;
    }

    private DsDriverVer unpreparedVersion() {
        DsDriverRes resource = new DsDriverRes();
        resource.setType("maven");
        resource.setName("org.test:test");
        resource.setPrepared(false);

        DsDriverVer version = new DsDriverVer();
        version.setVersion("4.1.2");
        version.setResources(List.of(resource));
        return version;
    }

    private static void writeJarWithCorruptEntry(File jarFile) throws IOException {
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(jarFile.toPath()))) {
            output.putNextEntry(new ZipEntry("META-INF/"));
            output.closeEntry();
            output.putNextEntry(new ZipEntry("META-INF/corrupt.txt"));
            output.write("corrupt".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }

        byte[] bytes = Files.readAllBytes(jarFile.toPath());
        // The fixed fixture places the corrupt.txt entry data at this offset.
        int dataOffset = 85;
        bytes[dataOffset] ^= 0xff;
        bytes[dataOffset + 5] ^= 0xff;
        Files.write(jarFile.toPath(), bytes);
    }
}
