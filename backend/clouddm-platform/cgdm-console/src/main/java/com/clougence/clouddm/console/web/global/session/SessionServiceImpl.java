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
package com.clougence.clouddm.console.web.global.session;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.constants.LoginAuthType;
import com.clougence.clouddm.console.web.util.NamedThreadFactory;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.mapper.openapi.DmOpenApiIdempotencyMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthSessionDO;
import com.clougence.utils.StringUtils;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class SessionServiceImpl implements SessionService, UnifiedPostConstruct {

    private static final int           CLEAN_BATCH = 500;

    @Resource
    private AuthDal                    authDal;
    @Resource
    private SessionConfig              sessionConfig;
    @Resource
    private ApplicationEventPublisher  eventPublisher;
    @Resource
    private DmOpenApiIdempotencyMapper idempotencyMapper;
    @Resource
    private ConsoleClusterService      cluster;

    private ScheduledExecutorService   cleanerExecutor;

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public String create(String uid, LoginAuthType loginType) {
        String token = SessionTokens.newToken();

        long now = DmTime.now().getTime();
        DmAuthSessionDO session = new DmAuthSessionDO();
        session.setUid(uid);
        session.setTokenHash(SessionTokens.sha256Hex(token));
        session.setLoginType(loginType == null ? null : loginType.name());
        session.setExpireTimeMs(now + sessionConfig.activityWindowMs());
        authDal.sessionMapper().insert(session);
        return token;
    }

    @Override
    public SessionPrincipal authenticate(HttpServletRequest request) {
        String token = SessionCookieService.extractToken(request);
        if (token == null) {
            return null;
        }
        return toValidPrincipal(authDal.sessionMapper().queryByTokenHash(SessionTokens.sha256Hex(token)));
    }

    @Override
    public SessionPrincipal authenticateById(Long sessionId) {
        if (sessionId == null) {
            return null;
        }
        return toValidPrincipal(authDal.sessionMapper().selectById(sessionId));
    }

    private SessionPrincipal toValidPrincipal(DmAuthSessionDO session) {
        if (session == null) {
            return null;
        }

        long now = DmTime.now().getTime();
        if (session.getExpireTimeMs() <= now) {
            return null;
        }

        long createdTimeMs = session.getGmtCreate().getTime();
        if (sessionConfig.absoluteDeadlineMs(createdTimeMs) <= now) {
            return null;
        }
        return new SessionPrincipal(session.getId(), session.getUid(), LoginAuthType.valueOfCode(session.getLoginType()), createdTimeMs, session.getExpireTimeMs());
    }

    @Override
    public Map<Long, SessionPrincipal> authenticateByIds(Collection<Long> sessionIds) {
        Map<Long, SessionPrincipal> valid = new HashMap<>();
        for (DmAuthSessionDO s : authDal.sessionMapper().queryByIds(sessionIds)) {
            SessionPrincipal p = toValidPrincipal(s);
            if (p != null) {
                valid.put(p.getSessionId(), p);
            }
        }
        return valid;
    }

    @Override
    public void renewIfNeeded(SessionPrincipal principal) {
        long now = DmTime.now().getTime();
        long absoluteDeadline = sessionConfig.absoluteDeadlineMs(principal.getCreatedTimeMs());
        if (principal.getExpireTimeMs() <= now || absoluteDeadline <= now) {
            return;
        }
        if (principal.getExpireTimeMs() - now > sessionConfig.renewalThresholdMs()) {
            return;
        }
        long target = Math.min(now + sessionConfig.activityWindowMs(), absoluteDeadline);
        if (target <= principal.getExpireTimeMs()) {
            return;
        }
        authDal.sessionMapper().renewCas(principal.getSessionId(), principal.getExpireTimeMs(), target);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    @Override
    public void revokeUserSessions(String uid) {
        if (StringUtils.isBlank(uid)) {
            return;
        }
        authDal.sessionMapper().deleteByUid(uid);
        authDal.mfaChallengeMapper().deleteByUid(uid);
        eventPublisher.publishEvent(new SessionRevokedEvent(null, uid));
    }

    @Transactional(propagation = Propagation.REQUIRED)
    @Override
    public void revokeCurrentSession(HttpServletRequest request) {
        String token = SessionCookieService.extractToken(request);
        if (token == null) {
            return;
        }
        DmAuthSessionDO session = authDal.sessionMapper().queryByTokenHash(SessionTokens.sha256Hex(token));
        if (session == null) {
            return;
        }
        authDal.sessionMapper().deleteById(session.getId());
        eventPublisher.publishEvent(new SessionRevokedEvent(session.getId(), null));
    }

    @Override
    public void init() {
        if (cleanerExecutor != null) {
            return;
        }
        cleanerExecutor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("auth-session-cleaner", true));
        cleanerExecutor.scheduleAtFixedRate(this::cleanExpiredSessions, 60, 60, TimeUnit.SECONDS);
        cleanerExecutor.scheduleWithFixedDelay(this::cleanExpiredOpenApiNonces, 60, 60, TimeUnit.SECONDS);
        cleanerExecutor.scheduleWithFixedDelay(this::cleanExpiredOpenApiIdempotency, 60, 60, TimeUnit.SECONDS);
    }

    private void cleanExpiredSessions() {
        if (!cluster.isSchedulerLeader()) {
            return;
        }

        try {
            long now = DmTime.now().getTime();
            int deleted = authDal.sessionMapper().deleteExpiredByExpire(now, CLEAN_BATCH);
            if (deleted > 0) {
                log.info("Deleted {} expired auth sessions.", deleted);
            }
        } catch (Exception e) {
            log.error("Clean expired auth sessions failed.", e);
        }
    }

    private void cleanExpiredOpenApiNonces() {
        try {
            while (cluster.isSchedulerLeader() && authDal.openApiAuthMapper().deleteExpiredNonces(CLEAN_BATCH) == CLEAN_BATCH) {
                // Commit each batch before deleting the next one.
            }
        } catch (Exception e) {
            log.error("Clean expired OpenAPI nonces failed.", e);
        }
    }

    private void cleanExpiredOpenApiIdempotency() {
        try {
            while (cluster.isSchedulerLeader() && idempotencyMapper.deleteExpired(CLEAN_BATCH) == CLEAN_BATCH) {
                // Commit each batch before deleting the next one.
            }
        } catch (Exception e) {
            log.error("Clean expired OpenAPI idempotency records failed.", e);
        }
    }

    @Override
    @PreDestroy
    public void stop() {
        if (cleanerExecutor != null) {
            cleanerExecutor.shutdown();
            cleanerExecutor = null;
        }
    }

}
