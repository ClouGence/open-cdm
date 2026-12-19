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

import java.io.PrintWriter;
import java.lang.reflect.Method;

import org.springframework.lang.Nullable;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.util.RdpLocal;
import com.clougence.clouddm.console.web.util.RdpWebUtils;
import com.clougence.utils.io.IOUtils;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.annotation.Resource;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class WebSessionInterceptor implements AsyncHandlerInterceptor {

    @Resource
    private WebSessionManager sessionManager;
    @Resource
    private ConsoleConfig     config;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // Async completion dispatches reuse the authentication already established on the initial request.
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }

        RdpWebUtils.initLocal(config, request);

        if (handler instanceof ResourceHttpRequestHandler) {
            return true;
        }

        SessionCheckResult checkResult = null;
        boolean success = false;
        try {
            RequestAuth requestAuth = null;
            if (handler instanceof HandlerMethod handlerMethod) {
                Method targetMethod = handlerMethod.getMethod();
                requestAuth = targetMethod.getAnnotation(RequestAuth.class);
                if (requestAuth == null) {
                    requestAuth = targetMethod.getDeclaringClass().getAnnotation(RequestAuth.class);
                }
            }
            checkResult = sessionManager.preHandle(request, response, requestAuth);

            if (checkResult.isSuccess()) {
                success = true;
                return true;
            }
        } finally {
            // failed preHandle never reaches afterCompletion; drop thread state now
            if (!success) {
                clearRequestContext();
            }
        }

        response.setStatus(checkResult.getErrorCode());
        PrintWriter writer = null;
        try {
            ObjectMapper om = new ObjectMapper();
            String content = om.writeValueAsString(checkResult);
            response.setCharacterEncoding("utf-8");
            writer = response.getWriter();
            writer.write(content);
            writer.flush();
        } finally {
            IOUtils.closeQuietly(writer);
        }
        return false;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        clearRequestContext();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) {
        clearRequestContext();
    }

    private void clearRequestContext() {
        RdpWebUtils.cleanLocal();
        RdpLocal.setLocal(null);
    }
}
