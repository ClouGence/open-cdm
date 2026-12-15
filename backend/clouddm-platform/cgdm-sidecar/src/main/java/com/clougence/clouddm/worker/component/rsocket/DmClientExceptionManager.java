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
package com.clougence.clouddm.worker.component.rsocket;

import com.clougence.clouddm.api.common.exception.SessionLimitException;
import com.clougence.clouddm.comm.component.RSocketExceptionManager;
import com.clougence.clouddm.comm.model.RSocketRespDTO;
import com.clougence.clouddm.comm.util.RSocketRespUtil;

/**
 * @author wanshao create time is 2021/1/14
 **/
public class DmClientExceptionManager implements RSocketExceptionManager {

    @Override
    public RSocketRespDTO<?> buildErrorResponse(Throwable cause, String message) {
        if (cause instanceof SessionLimitException limit) {
            return RSocketRespUtil.buildError(limit.getErrorCode(), limit.getMessage(), String.valueOf(limit.getLimit()));
        }
        return RSocketExceptionManager.super.buildErrorResponse(cause, message);
    }

    @Override
    public void saveExcOrAlert(Throwable throwable) {
        // todo later can report exception to console and save to sentry
    }
}
