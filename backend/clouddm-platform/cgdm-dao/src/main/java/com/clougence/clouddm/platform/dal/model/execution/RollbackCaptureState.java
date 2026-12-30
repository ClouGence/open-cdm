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
package com.clougence.clouddm.platform.dal.model.execution;

import java.util.Date;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class RollbackCaptureState {

    private static final int MAX_RETRIES = 3;

    private BackupStatus     status      = BackupStatus.PREPARING;

    private String           errorMessage;

    private long             expiresAt;

    private int              attempts;

    private Integer          maxAttempts;

    private Integer          preparationFailures;

    private Long             retryAt;

    public boolean canCapture(Date now) {
        return expiresAt > now.getTime() && (status == BackupStatus.COMMITTED_PENDING || status == BackupStatus.CAPTURE_FAILED);
    }

    public boolean retryScheduled(Date now) {
        // A final unacknowledged claim still needs to be marked failed after its deadline.
        boolean needsResolution = !retriesExhausted() || status == BackupStatus.COMMITTED_PENDING;
        return retryAt != null && needsResolution && canCapture(now);
    }

    public boolean retryDue(Date now) {
        return retryScheduled(now) && retryAt <= now.getTime();
    }

    public boolean retriesExhausted() {
        return attempts >= effectiveMaxAttempts() || (preparationFailures != null && preparationFailures >= MAX_RETRIES);
    }

    public void scheduleManualRetry(long now) {
        status = BackupStatus.COMMITTED_PENDING;
        errorMessage = null;
        preparationFailures = null;
        if (attempts >= effectiveMaxAttempts()) {
            maxAttempts = attempts + 1;
        }

        retryAt = now;
    }

    private int effectiveMaxAttempts() {
        return maxAttempts != null ? maxAttempts : MAX_RETRIES;
    }

    public void failPreparation(String message, long nextRetry) {
        preparationFailures = preparationFailures == null ? 1 : preparationFailures + 1;
        status = BackupStatus.CAPTURE_FAILED;
        errorMessage = message;
        retryAt = retriesExhausted() ? null : nextRetry;
    }

    public void finish(BackupStatus status) {
        this.status = status;
        retryAt = null;
        errorMessage = null;
    }

    public void claim(long deadline) {
        status = BackupStatus.COMMITTED_PENDING;
        errorMessage = null;
        preparationFailures = null;
        attempts++;
        retryAt = deadline;
    }
}
