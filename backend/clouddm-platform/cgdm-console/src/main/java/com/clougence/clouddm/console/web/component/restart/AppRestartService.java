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
package com.clougence.clouddm.console.web.component.restart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.utils.ExceptionUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AppRestartService {

    private static final String RESTART_FLAG_FILE   = ".restarting";

    private static final long   RESTART_FLAG_TTL_MS = 120_000L;

    private final AtomicBoolean restartScheduled    = new AtomicBoolean(false);

    public void scheduleRestart(long delayMs) throws IOException {
        Path restartFlag = resolveRestartFlagPath();
        Files.write(restartFlag, String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
        log.info("[App Restart Service] Restart flag written: {}", restartFlag);

        if (this.restartScheduled.compareAndSet(false, true)) {
            new Thread(() -> {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }

                log.info("[App Restart Service] Exiting process for restart...");
                System.exit(0);
            }, "app-restart-thread").start();
        }
    }

    public void clearStaleRestartFlag() {
        Path restartFlag = resolveRestartFlagPath();
        try {
            if (Files.deleteIfExists(restartFlag)) {
                log.info("[App Restart Service] Removed stale restart marker: {}", restartFlag);
            }
        } catch (IOException e) {
            log.warn("[App Restart Service] Remove stale restart marker failed: {}, reason: {}", restartFlag, ExceptionUtils.getRootCauseMessage(e));
        }
    }

    public boolean isRestartPending() {
        Path restartFlag = resolveRestartFlagPath();
        if (!Files.isRegularFile(restartFlag)) {
            return false;
        }

        try {
            String flagValue = Files.readString(restartFlag, StandardCharsets.UTF_8).trim();
            long restartAt = Long.parseLong(flagValue);
            return System.currentTimeMillis() - restartAt <= RESTART_FLAG_TTL_MS;
        } catch (IOException | NumberFormatException e) {
            return false;
        }
    }

    private Path resolveRestartFlagPath() {
        return Paths.get(GlobalConfUtils.getAppHome(), RESTART_FLAG_FILE);
    }
}
