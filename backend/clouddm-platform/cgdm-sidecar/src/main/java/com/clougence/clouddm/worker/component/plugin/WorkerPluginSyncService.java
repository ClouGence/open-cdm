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
package com.clougence.clouddm.worker.component.plugin;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.AppRestarter;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.console.plugin.CommercialPluginRService;
import com.clougence.clouddm.api.console.plugin.PluginPackageDTO;
import com.clougence.clouddm.api.console.plugin.PluginStatus;
import com.clougence.clouddm.api.console.plugin.WorkerPluginStateDTO;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.platform.plugin.*;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.clouddm.worker.component.report.ReportUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class WorkerPluginSyncService {

    private final CommercialPluginInstaller         installer = new CommercialPluginInstaller();

    private final ScheduledExecutorService          executor  = Executors.newSingleThreadScheduledExecutor( //
            ThreadUtils.daemonThreadFactory(getClass().getClassLoader(), "plugin-sync-%s") //
    );

    private final Map<String, WorkerPluginStateDTO> startup   = new LinkedHashMap<>();

    @Resource
    private CommercialPluginRService                service;

    private List<WorkerPluginStateDTO>              reported;

    private boolean                                 loadResultsApplied;

    // The loader scans all visible JARs before RPC connects. Only promote fully verified downloads here.
    public void prepareStartup() throws IOException {
        Path directory = installer.getDirectory();
        Files.createDirectories(directory);
        try (DirectoryStream<Path> temps = Files.newDirectoryStream(directory, ".download-*.tmp")) {
            for (Path temp : temps) {
                Files.deleteIfExists(temp);
            }
        }

        Set<String> removed = new HashSet<>();
        Map<String, String[]> latestPending = new HashMap<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, ".plugin-*")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String removeId = parseRemoveId(name);
                if (removeId != null) {
                    removed.add(removeId);
                    deleteOtherVersions(removeId, null);
                    Files.delete(file);
                    continue;
                }

                String[] pending = parsePending(name);
                if (pending == null) {
                    continue;
                }

                String id = pending[1];
                String[] existing = latestPending.get(id);
                if (existing == null || Long.parseLong(pending[2].substring(1)) > Long.parseLong(existing[2].substring(1))) {
                    latestPending.put(id, pending);
                    if (existing != null) {
                        Files.deleteIfExists(directory.resolve(pendingFileName(existing)));
                    }
                } else {
                    Files.deleteIfExists(file);
                }
            }
        }

        Map<Path, CommercialPluginMetadata> promoted = new HashMap<>();
        for (Map.Entry<String, String[]> entry : latestPending.entrySet()) {
            String id = entry.getKey();
            String[] pending = entry.getValue();
            Path file = directory.resolve(pendingFileName(pending));
            if (removed.contains(id)) {
                Files.deleteIfExists(file);
                continue;
            }

            String versionId = pending[2].substring(1);
            String hash = pending[3];
            CommercialPluginMetadata metadata;
            try {
                metadata = inspectSidecarJar(file, hash);
            } catch (Exception e) {
                Files.deleteIfExists(file);
                log.warn("Discarded invalid staged plugin {}", file.getFileName(), e);
                continue;
            }

            Path target = installer.resolveTarget(id, versionId, hash);
            installer.publish(file, target);
            deleteOtherVersions(id, target);
            promoted.put(target, metadata);
        }

        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.jar")) {
            for (Path path : files) {
                Long version = installer.workerVersion(path);
                if (version == null) {
                    continue;
                }

                try {
                    CommercialPluginMetadata metadata = promoted.get(path);
                    if (metadata == null) {
                        metadata = inspectSidecarJar(path, installer.workerShaPrefix(path));
                    }

                    if (startup.containsKey(metadata.getPluginKey())) {
                        throw new IOException("Duplicate plugin " + metadata.getPluginKey());
                    }

                    WorkerPluginStateDTO state = new WorkerPluginStateDTO();
                    state.setPluginKey(metadata.getPluginKey());
                    state.setPluginName(metadata.getPluginName());
                    state.setPluginVersion(metadata.getVersion());
                    state.setVersionId(version);
                    startup.put(metadata.getPluginKey(), state);
                } catch (Exception e) {
                    log.warn("Removing invalid managed plugin {}", path, e);
                    Files.delete(path);
                }
            }
        }
    }

    private CommercialPluginMetadata inspectSidecarJar(Path path, String expectedShaPrefix) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !installer.digest(path).startsWith(expectedShaPrefix)) {
            throw new IOException("Plugin checksum mismatch");
        }

        CommercialPluginMetadata metadata = CommercialPluginInspector.inspect(path.toFile());
        if (!metadata.getPluginType().includes(PluginType.SIDECAR) || !GlobalConfUtils.getAppVersion().equals(metadata.getSdkVersion())) {
            throw new IOException("Incompatible plugin " + metadata.getPluginKey());
        }
        return metadata;
    }

    private void deleteOtherVersions(String id, Path keep) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(installer.getDirectory(), "plugin-" + id + "-v*.jar")) {
            for (Path file : files) {
                if (installer.isManaged(file) && !file.equals(keep)) {
                    Files.delete(file);
                }
            }
        }
    }

    private String parseRemoveId(String name) {
        if (!name.startsWith(".plugin-") || !name.endsWith(".remove")) {
            return null;
        }

        String id = name.substring(".plugin-".length(), name.length() - ".remove".length());
        return installer.isDigits(id) ? id : null;
    }

    private String[] parsePending(String name) {
        if (!name.startsWith(".plugin-") || !name.endsWith(".pending")) {
            return null;
        }

        String base = name.substring(1, name.length() - ".pending".length());
        String[] parts = base.split("-");
        if (parts.length != 4 || !"plugin".equals(parts[0]) || !parts[2].startsWith("v") || !installer.isHex(parts[3], 64)) {
            return null;
        }

        if (!installer.isDigits(parts[1]) || !installer.isDigits(parts[2].substring(1))) {
            return null;
        }
        return parts;
    }

    private String pendingFileName(String[] parts) {
        return "." + parts[0] + "-" + parts[1] + "-" + parts[2] + "-" + parts[3] + ".pending";
    }

    public void start() {
        AppRestarter.clearStaleRestartFlag();
        executor.scheduleWithFixedDelay(this::synchronize, 0, 30, TimeUnit.SECONDS);
    }

    private void applyStartupLoadResults() {
        if (loadResultsApplied) {
            return;
        }

        loadResultsApplied = true;
        Map<Long, WorkerPluginStateDTO> byVersion = new HashMap<>();
        for (WorkerPluginStateDTO state : startup.values()) {
            if (state.getVersionId() != null) {
                byVersion.put(state.getVersionId(), state);
            }
        }

        for (PluginLoadResult result : PluginManager.getPluginLoadResults()) {
            Long version = installer.workerVersion(Path.of(result.sourcePath()).toAbsolutePath().normalize());
            WorkerPluginStateDTO state = version == null ? null : byVersion.get(version);
            if (state != null) {
                state.setLoaded(result.loaded());
                state.setErrorMessage(StringUtils.left(result.failureReason(), 1024));
            }
        }
    }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
    }

    private void synchronize() {
        try {
            applyStartupLoadResults();
            WorkerIdentity identity = ReportUtils.getIdentity();
            List<PluginPackageDTO> packages = Objects.requireNonNull(service.fetchPluginManifest(identity));
            Map<String, WorkerPluginStateDTO> states = new LinkedHashMap<>();
            for (WorkerPluginStateDTO loaded : startup.values()) {
                WorkerPluginStateDTO state = new WorkerPluginStateDTO();
                state.setPluginKey(loaded.getPluginKey());
                state.setPluginName(loaded.getPluginName());
                state.setVersionId(loaded.getVersionId());
                state.setPluginVersion(loaded.getPluginVersion());
                state.setLoaded(loaded.isLoaded());
                state.setErrorMessage(loaded.getErrorMessage());
                states.put(state.getPluginKey(), state);
            }

            Set<String> desired = new HashSet<>();
            for (PluginPackageDTO pkg : packages) {
                desired.add(Long.toString(pkg.getPluginId()));
                WorkerPluginStateDTO state = states.computeIfAbsent(pkg.getPluginKey(), key -> new WorkerPluginStateDTO());
                state.setPluginKey(pkg.getPluginKey());
                state.setPluginName(pkg.getPluginName());
            }

            reconcileRemovals(desired);
            for (PluginPackageDTO pkg : packages) {
                WorkerPluginStateDTO state = states.get(pkg.getPluginKey());
                try {
                    syncPackage(identity, pkg, state);
                } catch (Exception e) {
                    log.warn("Failed to synchronize plugin {}", pkg.getPluginKey(), e);
                }
            }

            report(identity, states);
        } catch (Exception e) {
            log.warn("Sidecar plugin sync failed", e);
        }
    }

    private void reconcileRemovals(Set<String> desired) throws IOException {
        Path directory = installer.getDirectory();
        Set<String> toRemove = new HashSet<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String removeId = parseRemoveId(name);
                String[] pending = parsePending(name);
                if (removeId != null && desired.contains(removeId) || pending != null && !desired.contains(pending[1])) {
                    Files.deleteIfExists(file);
                }

                String id = installer.workerPluginId(file);
                if (id != null && !desired.contains(id)) {
                    toRemove.add(id);
                }
            }
        }

        for (String id : toRemove) {
            Path marker = directory.resolve(".plugin-" + id + ".remove");
            if (Files.notExists(marker)) {
                Files.createFile(marker);
            }
        }
    }

    private void syncPackage(WorkerIdentity identity, PluginPackageDTO pkg, WorkerPluginStateDTO state) throws IOException {
        Path directory = installer.getDirectory();
        Path target = installer.target(pkg);
        String prefix = ".plugin-" + pkg.getPluginId() + "-v";
        Path pending = directory.resolve(prefix + pkg.getVersionId() + "-" + pkg.getFileSha256() + ".pending");
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, prefix + "*.pending")) {
            for (Path entry : entries) {
                if (parsePending(entry.getFileName().toString()) != null && !entry.equals(pending)) {
                    Files.delete(entry);
                }
            }
        }

        if (!GlobalConfUtils.getAppVersion().equals(pkg.getSdkVersion())) {
            state.setPluginStatus(PluginStatus.INCOMPATIBLE);
            state.setErrorMessage("Plugin requires SDK " + pkg.getSdkVersion());
            return;
        }

        if (!installer.matches(target, pkg) && !installer.matches(pending, pkg)) {
            for (PluginLoadResult load : PluginManager.getPluginLoadResults()) {
                if (pkg.getPluginKey().equals(load.pluginClass()) && !installer.isManaged(Path.of(load.sourcePath()).toAbsolutePath().normalize())) {
                    throw new IOException("Plugin conflicts with a local plugin");
                }
            }

            if (Files.getFileStore(directory).getUsableSpace() < pkg.getFileSize()) {
                throw new IOException("Insufficient disk space for plugin");
            }

            Path temp = Files.createTempFile(directory, ".download-" + pkg.getVersionId() + "-", ".tmp");
            try {
                download(identity, pkg, temp);
                installer.verify(temp, pkg, PluginType.SIDECAR);
                installer.publish(temp, pending);
            } finally {
                Files.deleteIfExists(temp);
            }
        }

        if (state.isLoaded() || !Objects.equals(state.getVersionId(), pkg.getVersionId())) {
            state.setErrorMessage(null);
        }
    }

    private void download(WorkerIdentity identity, PluginPackageDTO pkg, Path temp) throws IOException {
        try (OutputStream out = Files.newOutputStream(temp)) {
            long offset = 0;
            while (offset < pkg.getFileSize()) {
                int length = (int) Math.min(CommercialPluginRService.BLOCK_SIZE, pkg.getFileSize() - offset);
                byte[] bytes = service.readPluginPackage(identity, pkg.getPluginId(), pkg.getVersionId(), offset, length);
                if (bytes == null || bytes.length != length) {
                    throw new IOException("Incomplete plugin package");
                }

                out.write(bytes);
                offset += length;
            }
        }
    }

    private void report(WorkerIdentity identity, Map<String, WorkerPluginStateDTO> states) {
        List<WorkerPluginStateDTO> snapshot = new ArrayList<>(states.values());
        if (snapshot.equals(reported)) {
            return;
        }

        service.reportPluginState(identity, snapshot);
        reported = snapshot;
    }
}
