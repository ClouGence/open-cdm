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
package com.clougence.clouddm.console.web.global.handler;

import org.slf4j.MDC;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import com.clougence.clouddm.api.common.DmTime;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class TimeCostInterceptor implements AsyncHandlerInterceptor {

    //before the actual handler will be executed
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Long startTime = (Long) request.getAttribute("req_start_time");
        if (startTime == null) {
            startTime = DmTime.millis();
            request.setAttribute("req_start_time", startTime);
        }
        MDC.put("req_start_time", String.valueOf(startTime));
        return true;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        MDC.remove("req_start_time");
    }

    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception arg3) {
        long startTime = (Long) request.getAttribute("req_start_time");
        long endTime = DmTime.millis();
        long executeTime = endTime - startTime;

        if (executeTime > 1500) {
            log.info("request execution time is too long of '" + request.getRequestURI() + "' cost time:" + executeTime + ", start time:" + startTime);
        }

        MDC.remove("req_start_time");
    }

}
