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
package com.clougence.clouddm.pkg.drivers;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.clougence.clouddm.inner.drivers.loader.MavenResourcePreparer;
import com.clougence.drivers.def.FamilyDef;
import com.clougence.drivers.def.ResDef;
import com.clougence.drivers.def.VerDef;
import com.clougence.drivers.factory.DefaultDriverLoader;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.FileUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * Build-time tool that resolves the full offline driver bundle from every plugin drivers.xml.
 *
 * All xml files are loaded into one DefaultDriverLoader, so families and versions merge exactly
 * the way the runtime plugin loading merges them, and the produced files.idx resource ids match
 * what the runtime expects. Only maven resources can be resolved here; file resources (e.g.
 * GoldenDB) have no download source and are reported as requiring manual installation.
 *
 * Versions whose maven resources are already fully prepared in the output directory are skipped,
 * so re-runs after adding one driver version only download the new files. Version directories
 * that no longer correspond to any declared driver are pruned at the end.
 */
@Slf4j
public class OfflineDriverBundler {

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            log.error("usage: OfflineDriverBundler <outputDir> <drivers.xml> [more drivers.xml...]");
            System.exit(2);
        }

        File outputDir = new File(args[0]);
        List<File> xmlFiles = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            File xmlFile = new File(args[i]);
            if (!xmlFile.isFile()) {
                log.error("drivers.xml not found: {}", xmlFile.getAbsolutePath());
                System.exit(2);
            }
            xmlFiles.add(xmlFile);
        }

        Set<String> exclusions = loadExclusions();
        List<OfflineDriverCompatibility> compatibilityAliases = loadCompatibilityAliases();

        DefaultDriverLoader loader = new DefaultDriverLoader(outputDir, System.getProperties());
        loader.registerPreparer("maven", MavenResourcePreparer::new);
        for (File xmlFile : xmlFiles) {
            try (InputStream input = new FileInputStream(xmlFile)) {
                loader.loadDriverXml(input);
            }
        }

        List<VerDef> toPrepare = new ArrayList<>();
        List<String> manualOnly = new ArrayList<>();
        List<String> upToDate = new ArrayList<>();
        List<String> excluded = new ArrayList<>();
        Set<String> expectedDirs = new HashSet<>();
        collectVersions(loader, exclusions, toPrepare, manualOnly, upToDate, excluded, expectedDirs);
        log.info("offline driver scan complete: {} to resolve, {} up-to-date, {} manual-only, {} excluded", toPrepare.size(), upToDate.size(), manualOnly.size(), excluded.size());

        List<String> failures = prepareAll(loader, toPrepare);
        if (!failures.isEmpty()) {
            log.info("retrying {} failed versions serially", failures.size());
            failures = retrySerially(loader, toPrepare, failures);
        }

        int appliedCompatibilityAliases = applyCompatibilityAliases(loader, compatibilityAliases);
        pruneOutputDir(outputDir, expectedDirs);

        // ---- summary ----
        for (String manual : manualOnly) {
            log.warn("manual installation required, no download source: {}", manual);
        }
        for (String excludedKey : excluded) {
            log.warn("excluded as known-unresolvable: {}", excludedKey);
        }
        log.info("offline driver bundle completed: {} resolved, {} up-to-date, {} manual-only, {} excluded, {} failed, {} compatibility aliases, outputDir={}",//
                toPrepare.size() - failures.size(), upToDate.size(), manualOnly.size(), excluded.size(), failures.size(), appliedCompatibilityAliases, outputDir.getAbsolutePath());
        if (!failures.isEmpty()) {
            log.error("offline driver bundle failed versions: {}", failures);
            System.exit(1);
        }
    }

    private static void collectVersions(DefaultDriverLoader loader, Set<String> exclusions, List<VerDef> toPrepare,//
                                        List<String> manualOnly, List<String> upToDate, List<String> excluded, Set<String> expectedDirs) {
        for (String familyName : loader.familyNames()) {
            FamilyDef family = loader.findDriver(familyName);
            for (VerDef version : family.versions) {
                String versionKey = version.getFamilyName() + "/" + version.getVersion();
                if (exclusions.contains(versionKey)) {
                    // excluded versions are not part of the expected layout: any partially
                    // resolved directory left by an earlier attempt gets pruned at the end.
                    excluded.add(versionKey);
                    continue;
                }

                expectedDirs.add(version.getRelativeDir().getPath().replace(File.separatorChar, '/'));

                List<ResDef> mavenResources = mavenResources(version);
                if (mavenResources.isEmpty()) {
                    manualOnly.add(versionKey);
                    continue;
                }
                if (allPrepared(mavenResources)) {
                    upToDate.add(versionKey);
                    continue;
                }
                toPrepare.add(version);
            }
        }
    }

    private static Set<String> loadExclusions() throws Exception {
        Set<String> exclusions = new HashSet<>();
        String exclusionsPath = StringUtils.trimToNull(System.getProperty("cg.offline.driver.exclusions"));
        if (exclusionsPath == null) {
            return exclusions;
        }

        File exclusionsFile = new File(exclusionsPath);
        if (!exclusionsFile.isFile()) {
            log.error("exclusions file not found: {}", exclusionsFile.getAbsolutePath());
            System.exit(2);
        }

        for (String line : Files.readAllLines(exclusionsFile.toPath(), StandardCharsets.UTF_8)) {
            String entry = stripComment(line);
            if (entry != null) {
                exclusions.add(entry);
            }
        }
        log.info("loaded {} offline driver exclusions from {}", exclusions.size(), exclusionsFile.getAbsolutePath());
        return exclusions;
    }

    private static List<OfflineDriverCompatibility> loadCompatibilityAliases() throws Exception {
        List<OfflineDriverCompatibility> aliases = new ArrayList<>();
        String compatibilityPath = StringUtils.trimToNull(System.getProperty("cg.offline.driver.compatibility"));
        if (compatibilityPath == null) {
            return aliases;
        }

        File compatibilityFile = new File(compatibilityPath);
        if (!compatibilityFile.isFile()) {
            log.error("compatibility file not found: {}", compatibilityFile.getAbsolutePath());
            System.exit(2);
        }

        List<String> lines = Files.readAllLines(compatibilityFile.toPath(), StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = stripComment(lines.get(i));
            if (line == null) {
                continue;
            }

            String[] segments = line.split("\\|", -1);
            if (segments.length != 3) {
                throw new IllegalArgumentException("invalid offline driver compatibility entry at " + compatibilityFile.getAbsolutePath() + ":" + (i + 1));
            }
            String versionKey = StringUtils.trimToNull(segments[0]);
            String legacyCoordinate = StringUtils.trimToNull(segments[1]);
            String currentCoordinate = StringUtils.trimToNull(segments[2]);
            if (versionKey == null || legacyCoordinate == null || currentCoordinate == null || StringUtils.equals(legacyCoordinate, currentCoordinate)) {
                throw new IllegalArgumentException("invalid offline driver compatibility entry at " + compatibilityFile.getAbsolutePath() + ":" + (i + 1));
            }
            aliases.add(new OfflineDriverCompatibility(versionKey, legacyCoordinate, currentCoordinate));
        }
        log.info("loaded {} offline driver compatibility aliases from {}", aliases.size(), compatibilityFile.getAbsolutePath());
        return aliases;
    }

    private static String stripComment(String line) {
        int commentIndex = line.indexOf('#');
        if (commentIndex >= 0) {
            return StringUtils.trimToNull(line.substring(0, commentIndex));
        }
        return StringUtils.trimToNull(line);
    }

    private static int applyCompatibilityAliases(DefaultDriverLoader loader, List<OfflineDriverCompatibility> aliases) throws IOException {
        int applied = 0;
        for (OfflineDriverCompatibility alias : aliases) {
            VerDef version = findVersion(loader, alias.getVersionKey());
            if (version == null) {
                log.warn("offline driver compatibility alias target is not declared: {}", alias.getVersionKey());
                continue;
            }
            if (applyCompatibilityAlias(version, alias)) {
                applied++;
            }
        }
        return applied;
    }

    private static VerDef findVersion(DefaultDriverLoader loader, String versionKey) {
        for (String familyName : loader.familyNames()) {
            FamilyDef family = loader.findDriver(familyName);
            for (VerDef version : family.versions) {
                if (StringUtils.equals(versionKey, version.getFamilyName() + "/" + version.getVersion())) {
                    return version;
                }
            }
        }
        return null;
    }

    private static boolean applyCompatibilityAlias(VerDef version, OfflineDriverCompatibility alias) throws IOException {
        for (ResDef resource : mavenResources(version)) {
            if (StringUtils.equals(alias.getLegacyCoordinate(), resource.getCoordinate())) {
                log.warn("offline driver compatibility alias skipped, legacy coordinate is declared directly: {}", alias.getVersionKey());
                return false;
            }
        }

        File indexFile = new File(version.getAbsoluteDir(), "files.idx");
        if (!indexFile.isFile()) {
            throw new IllegalStateException("compatibility alias target has no files.idx: " + alias.getVersionKey());
        }

        String currentId = Long.toString(alias.currentFilesIndexId());
        String legacyId = Long.toString(alias.legacyFilesIndexId());
        List<String> originalLines = Files.readAllLines(indexFile.toPath(), StandardCharsets.UTF_8);
        List<String> lines = new ArrayList<>();
        List<String> sourceLines = new ArrayList<>();
        for (String line : originalLines) {
            String resourceId = filesIndexLineResourceId(line);
            if (StringUtils.equals(currentId, resourceId)) {
                sourceLines.add(line);
            }
            if (!StringUtils.equals(legacyId, resourceId)) {
                lines.add(line);
            }
        }
        if (sourceLines.isEmpty()) {
            throw new IllegalStateException("compatibility alias source coordinate is not indexed: " + alias.getVersionKey());
        }

        for (String sourceLine : sourceLines) {
            String aliasLine = replaceFilesIndexResourceId(sourceLine, legacyId);
            if (!lines.contains(aliasLine)) {
                lines.add(aliasLine);
            }
        }
        if (!lines.equals(originalLines)) {
            Files.write(indexFile.toPath(), lines, StandardCharsets.UTF_8);
            log.info("applied offline driver compatibility alias: {} ({} -> {})", alias.getVersionKey(), alias.getLegacyCoordinate(), alias.getCurrentCoordinate());
        }
        return true;
    }

    private static String filesIndexLineResourceId(String line) {
        String trimmed = StringUtils.trimToNull(line);
        if (trimmed == null) {
            return null;
        }

        int firstSeparator = trimmed.indexOf(' ');
        if (firstSeparator < 0) {
            return null;
        }
        int secondSeparator = trimmed.indexOf(' ', firstSeparator + 1);
        if (secondSeparator < 0) {
            return null;
        }
        return StringUtils.trimToNull(trimmed.substring(firstSeparator + 1, secondSeparator));
    }

    private static String replaceFilesIndexResourceId(String line, String resourceId) {
        int firstSeparator = line.indexOf(' ');
        int secondSeparator = line.indexOf(' ', firstSeparator + 1);
        return line.substring(0, firstSeparator + 1) + resourceId + line.substring(secondSeparator);
    }

    private static List<String> prepareAll(DefaultDriverLoader loader, List<VerDef> toPrepare) throws Exception {
        int threads = Integer.parseInt(System.getProperty("cg.offline.driver.threads", "6"));
        ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, threads));
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (VerDef version : toPrepare) {
                futures.add(executor.submit(() -> prepareOne(loader, version)));
            }

            List<String> failures = new ArrayList<>();
            for (Future<String> future : futures) {
                String failure = future.get();
                if (failure != null) {
                    failures.add(failure);
                }
            }
            return failures;
        } finally {
            executor.shutdown();
        }
    }

    private static List<String> retrySerially(DefaultDriverLoader loader, List<VerDef> toPrepare, List<String> failures) {
        List<String> remaining = new ArrayList<>();
        for (VerDef version : toPrepare) {
            String versionKey = version.getFamilyName() + "/" + version.getVersion();
            if (!failures.contains(versionKey)) {
                continue;
            }
            String failure = prepareOne(loader, version);
            if (failure != null) {
                remaining.add(failure);
            }
        }
        return remaining;
    }

    private static String prepareOne(DefaultDriverLoader loader, VerDef version) {
        String versionKey = version.getFamilyName() + "/" + version.getVersion();
        try {
            // A changed coordinate leaves old resource-id lines in files.idx. They are ignored
            // at runtime but would make the offline archive dirty, so incomplete versions are
            // rebuilt from an empty version directory.
            File versionDir = version.getAbsoluteDir();
            if (versionDir != null && versionDir.exists()) {
                FileUtils.forceDelete(versionDir);
            }
            loader.prepareDriverVersion(version, resource -> !isMaven(resource), new OfflinePrepareProgress(versionKey));
        } catch (Exception e) {
            log.error("prepare {} interrupted, error={}", versionKey, e.getMessage(), e);
        }

        if (allPrepared(mavenResources(version))) {
            log.info("resolved {}", versionKey);
            return null;
        }
        return versionKey;
    }

    private static List<ResDef> mavenResources(VerDef version) {
        List<ResDef> result = new ArrayList<>();
        for (ResDef resource : version.getResources()) {
            if (isMaven(resource)) {
                result.add(resource);
            }
        }
        return result;
    }

    private static boolean isMaven(ResDef resource) {
        return resource != null && StringUtils.equalsIgnoreCase("maven", resource.getResourceType());
    }

    private static boolean allPrepared(List<ResDef> resources) {
        for (ResDef resource : resources) {
            if (!resource.isPrepared()) {
                return false;
            }
        }
        return true;
    }

    private static void pruneOutputDir(File outputDir, Set<String> expectedDirs) {
        File[] familyDirs = outputDir.listFiles();
        if (familyDirs == null) {
            return;
        }

        for (File familyDir : familyDirs) {
            if (!familyDir.isDirectory()) {
                continue;
            }

            try {
                File[] versionDirs = familyDir.listFiles();
                if (versionDirs != null) {
                    for (File versionDir : versionDirs) {
                        String relativeKey = familyDir.getName() + "/" + versionDir.getName();
                        if (versionDir.isDirectory() && !expectedDirs.contains(relativeKey)) {
                            log.info("pruning stale driver directory: {}", relativeKey);
                            FileUtils.forceDelete(versionDir);
                        }
                    }
                }

                File[] remaining = familyDir.listFiles();
                if (remaining == null || remaining.length == 0) {
                    FileUtils.forceDelete(familyDir);
                }
            } catch (Exception e) {
                log.error("prune driver directory failed: {}", familyDir.getAbsolutePath(), e);
            }
        }

        File analysisDir = new File(outputDir, ".maven-analysis");
        if (analysisDir.exists()) {
            try {
                FileUtils.forceDelete(analysisDir);
            } catch (Exception e) {
                log.error("delete maven analysis directory failed: {}", analysisDir.getAbsolutePath(), e);
            }
        }
    }
}
