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
package com.clougence.clouddm.worker.provider;

import com.clougence.clouddm.api.sidecar.session.drivers.DriversRService;
import com.clougence.clouddm.api.sidecar.session.drivers.DsDriverRes;
import com.clougence.clouddm.api.sidecar.session.drivers.DsDriverVer;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.drivers.DriverVersion;
import com.clougence.drivers.def.ResDef;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.FileUtils;
import com.clougence.utils.io.FilenameUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Slf4j
@Service
@RSocketApiClass
public class DriversRServiceProvider implements DriversRService {

    private static final String FILES_INDEX_NAME    = "files.idx";
    private static final String STAGE_PREFIX        = ".stage-";
    private static final String STAGE_BACKUP_PREFIX = ".stage-backup-";

    @Override
    public DsDriverVer refreshDriverVersion(RSocketSendDTO sendDTO, String familyName, String version) {
        DriverVersion driver = PluginManager.driverLoader().findDriver(familyName, version);
        if (driver != null) {
            PluginManager.driverLoader().refreshDriverVersion(driver);
            logUnpreparedDriverResource(driver);
            DsDriverVer ver = new DsDriverVer();
            ver.setVersion(driver.getVersion());
            ver.setDsFactory(driver.getDsFactory());

            List<ResDef> resList = driver.getResources();
            if (resList != null) {
                ver.setResources(resList.stream().map(r -> {
                    return DsDriverRes.of(r.getResourceType(), r.getCoordinate(), r.isPrepared());
                }).collect(Collectors.toList()));
            }
            return ver;
        }

        log.error("refresh driver version failed, driver not found, family={}, version={}, workerWsn={}",//
                familyName, version, sendDTO == null ? null : sendDTO.getWorkerSeqNumber());
        return null;
    }

    private void logUnpreparedDriverResource(DriverVersion driver) {
        if (driver == null || driver.isPrepared()) {
            return;
        }

        List<ResDef> resources = driver.getResources();
        if (resources == null || resources.isEmpty()) {
            log.error("refresh driver version failed, driver is not prepared, family={}, version={}",//
                    driver.getFamilyName(), driver.getVersion());
            return;
        }

        for (ResDef resource : resources) {
            if (resource == null || !resource.isPrepared()) {
                log.error("refresh driver version failed, resource is not prepared, family={}, version={}, resourceType={}, coordinate={}",//
                        driver.getFamilyName(), driver.getVersion(), resource == null ? null : resource.getResourceType(), resource == null ? null : resource.getCoordinate());
            }
        }
    }

    @Override
    public String beginDriverResourceStage(RSocketSendDTO sendDTO, String familyName, String version) {
        DriverVersion driver = findWritableDriverVersion(familyName, version);
        File driverDir = driver.getAbsoluteDir();
        if (driverDir == null || driverDir.getParentFile() == null) {
            throw new IllegalArgumentException("driver not found: " + familyName + " / " + version);
        }

        recoverInterruptedStaging(driverDir);

        String stageId = UUID.randomUUID().toString();
        File stageDir = new File(driverDir.getParentFile(), buildStageName(driverDir, stageId));
        if (!stageDir.mkdirs()) {
            throw new IllegalStateException("cannot create driver staging dir: " + stageDir.getAbsolutePath());
        }
        return stageId;
    }

    @Override
    public void transferDriverResource(RSocketSendDTO sendDTO, String familyName, String version, String stageId, String fileName, long offset, byte[] content) {
        DriverVersion driver = findWritableDriverVersion(familyName, version);
        File driverDir = driver.getAbsoluteDir();
        if (driverDir == null || StringUtils.isBlank(stageId)) {
            throw new IllegalArgumentException("driver not found: " + familyName + " / " + version);
        }

        String relativePath = FilenameUtils.normalize(fileName);
        if (relativePath == null) {
            throw new IllegalArgumentException("driver resource fileName is blank.");
        }

        File stageDir = resolveStageDir(driverDir, stageId);
        Path stageDirPath = stageDir.toPath().toAbsolutePath().normalize();
        Path filePath = stageDirPath.resolve(relativePath).normalize();
        if (!filePath.startsWith(stageDirPath)) {
            throw new IllegalArgumentException("unsupported driver resource fileName: " + fileName);
        }

        File file = filePath.toFile();
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("cannot create directory: " + parent.getAbsolutePath());
        }

        try (RandomAccessFile accessFile = new RandomAccessFile(file, "rw")) {
            accessFile.seek(offset);
            accessFile.write(content);
            accessFile.getFD().sync();
        } catch (IOException e) {
            throw new IllegalStateException("write resource failed: " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void commitDriverResourceStage(RSocketSendDTO sendDTO, String familyName, String version, String stageId, List<String> fileNames) {
        DriverVersion driver = findWritableDriverVersion(familyName, version);
        File driverDir = driver.getAbsoluteDir();
        if (driverDir == null || driverDir.getParentFile() == null) {
            throw new IllegalArgumentException("driver not found: " + familyName + " / " + version);
        }

        File parent = driverDir.getParentFile();
        File stageDir = resolveStageDir(driverDir, stageId);
        validateStageContents(stageDir, fileNames);

        File backupDir = new File(parent, buildBackupStageName(driverDir, stageId));
        try {
            if (driverDir.exists()) {
                Files.move(driverDir.toPath(), backupDir.toPath(), StandardCopyOption.ATOMIC_MOVE);
            }
            Files.move(stageDir.toPath(), driverDir.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            restoreFailedCommit(driverDir, stageDir, backupDir);
            throw new IllegalStateException("commit driver staging failed: " + stageDir.getAbsolutePath(), e);
        }

        if (backupDir.exists()) {
            try {
                FileUtils.forceDelete(backupDir);
            } catch (IOException e) {
                log.warn("cleanup driver staging backup failed, backupDir={}", backupDir.getAbsolutePath(), e);
            }
        }
    }

    @Override
    public void abortDriverResourceStage(RSocketSendDTO sendDTO, String familyName, String version, String stageId) {
        DriverVersion driver = findWritableDriverVersion(familyName, version);
        File driverDir = driver.getAbsoluteDir();
        if (driverDir == null || driverDir.getParentFile() == null || StringUtils.isBlank(stageId)) {
            return;
        }

        File stageDir = resolveStageDir(driverDir, stageId);
        try {
            FileUtils.forceDelete(stageDir);
        } catch (IOException e) {
            throw new IllegalStateException("abort driver staging failed: " + stageDir.getAbsolutePath(), e);
        }
    }

    private DriverVersion findWritableDriverVersion(String familyName, String version) {
        DriverVersion driver = PluginManager.driverLoader().findDriver(familyName, version);
        if (driver == null) {
            throw new IllegalArgumentException("driver not found: " + familyName + " / " + version);
        }
        return driver;
    }

    private File resolveStageDir(File driverDir, String stageId) {
        if (!UUID.fromString(stageId).toString().equals(stageId)) {
            throw new IllegalArgumentException("invalid driver staging id: " + stageId);
        }

        File stageDir = new File(driverDir.getParentFile(), buildStageName(driverDir, stageId));
        if (!stageDir.isDirectory()) {
            throw new IllegalArgumentException("driver staging dir not found: " + stageDir.getAbsolutePath());
        }
        return stageDir;
    }

    private String buildStageName(File driverDir, String stageId) {
        return buildStagePrefix(driverDir) + stageId;
    }

    private String buildBackupStageName(File driverDir, String stageId) {
        return buildBackupStagePrefix(driverDir) + stageId;
    }

    private String buildStagePrefix(File driverDir) {
        return STAGE_PREFIX + normalizeDriverVersion(driverDir) + "-";
    }

    private String buildBackupStagePrefix(File driverDir) {
        return STAGE_BACKUP_PREFIX + normalizeDriverVersion(driverDir) + "-";
    }

    private String normalizeDriverVersion(File driverDir) {
        String version = driverDir.getName().replace('/', ' ').replace('\\', ' ').trim();
        if (StringUtils.isBlank(version)) {
            throw new IllegalStateException("driver version is blank: " + driverDir.getAbsolutePath());
        }
        return version;
    }

    private void recoverInterruptedStaging(File driverDir) {
        String stagePrefix = buildStagePrefix(driverDir);
        String backupPrefix = buildBackupStagePrefix(driverDir);
        File[] stagingFiles = driverDir.getParentFile().listFiles((dir, name) -> name.startsWith(stagePrefix) || name.startsWith(backupPrefix));
        if (stagingFiles == null) {
            throw new IllegalStateException("cannot list driver staging dir: " + driverDir.getParentFile().getAbsolutePath());
        }

        if (!driverDir.exists()) {
            for (File stagingFile : stagingFiles) {
                if (stagingFile.isDirectory() && stagingFile.getName().startsWith(backupPrefix)) {
                    try {
                        Files.move(stagingFile.toPath(), driverDir.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    } catch (IOException e) {
                        throw new IllegalStateException("recover driver backup failed: " + stagingFile.getAbsolutePath(), e);
                    }
                    break;
                }
            }
        }

        for (File stagingFile : stagingFiles) {
            if (stagingFile.getPath().equals(driverDir.getPath())) {
                continue;
            }
            try {
                FileUtils.forceDelete(stagingFile);
            } catch (IOException e) {
                log.warn("cleanup driver staging file failed, file={}", stagingFile.getAbsolutePath(), e);
            }
        }
    }

    private void validateStageContents(File stageDir, List<String> fileNames) {
        if (CollectionUtils.isEmpty(fileNames)) {
            throw new IllegalArgumentException("driver staging file list is empty.");
        }

        Path stageDirPath = stageDir.toPath().toAbsolutePath().normalize();
        for (String fileName : fileNames) {
            String relativePath = StringUtils.trimToNull(fileName);
            if (relativePath == null) {
                throw new IllegalArgumentException("driver staging file name is blank.");
            }

            Path filePath = stageDirPath.resolve(FilenameUtils.normalize(relativePath)).normalize();
            if (!filePath.startsWith(stageDirPath) || !Files.isRegularFile(filePath) || !Files.isReadable(filePath)) {
                throw new IllegalArgumentException("missing driver staging file: " + fileName);
            }
            if (isArchiveFile(relativePath) && !isValidArchive(filePath.toFile())) {
                throw new IllegalArgumentException("corrupted driver staging archive: " + fileName);
            }
        }

        if (!Files.isRegularFile(stageDirPath.resolve(FILES_INDEX_NAME))) {
            throw new IllegalArgumentException("missing driver staging files index.");
        }
    }

    private boolean isArchiveFile(String fileName) {
        String normalized = fileName.toLowerCase(Locale.ROOT);
        return normalized.endsWith(".jar") || normalized.endsWith(".zip");
    }

    private boolean isValidArchive(File file) {
        try (ZipFile archiveFile = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> entries = archiveFile.entries();
            boolean hasFileEntry = false;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                hasFileEntry = true;
                try (InputStream inputStream = archiveFile.getInputStream(entry)) {
                    byte[] buffer = new byte[256 * 1024];
                    while (inputStream.read(buffer) >= 0) {
                        // Reading to EOF lets ZipFile verify the entry CRC when the stream is closed.
                    }
                }
            }
            return hasFileEntry;
        } catch (IOException | RuntimeException e) {
            log.error("driver staging archive validation failed, file={}", file.getAbsolutePath(), e);
            return false;
        }
    }

    private void restoreFailedCommit(File driverDir, File stageDir, File backupDir) {
        try {
            if (!driverDir.exists() && backupDir.isDirectory()) {
                Files.move(backupDir.toPath(), driverDir.toPath(), StandardCopyOption.ATOMIC_MOVE);
            }
            if (stageDir.exists()) {
                FileUtils.forceDelete(stageDir);
            }
        } catch (IOException restoreException) {
            log.error("restore driver staging commit failed, officialDir={}, stageDir={}, backupDir={}", driverDir.getAbsolutePath(), stageDir.getAbsolutePath(), backupDir
                .getAbsolutePath(), restoreException);
        }
    }
}
