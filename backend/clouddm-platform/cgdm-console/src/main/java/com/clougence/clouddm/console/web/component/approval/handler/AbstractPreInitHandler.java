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
package com.clougence.clouddm.console.web.component.approval.handler;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.exception.SessionLimitException;
import com.clougence.clouddm.console.web.component.approval.PreInitHandler;
import com.clougence.clouddm.console.web.component.approval.model.PreInitContext;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBiz;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.utils.ExceptionUtils;

import java.io.IOException;

/**
 * Owns the lifecycle of one pre-initialization analysis task.
 */
public abstract class AbstractPreInitHandler implements PreInitHandler {

    @Override
    public boolean supports(DmApprovalDO approval) {
        ApprovalBiz approBiz = approval.getApproBiz();
        return approBiz == ApprovalBiz.DM_QUERY || approBiz == ApprovalBiz.DM_CHANGE;
    }

    @Override
    public final String taskType() {
        return this.analysisType();
    }

    @Override
    public final boolean handle(PreInitContext context) throws IOException {
        try {
            context.start();
            this.doHandle(context);
            context.finish();
        } catch (Exception e) {
            for (Throwable cause : ExceptionUtils.getThrowables(e)) {
                if (cause instanceof ErrorMessageException error) {
                    if (error instanceof SessionLimitException limit) {
                        String msg = DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_ANALYSIS_SESSION_LIMIT, String.valueOf(limit.getLimit()));
                        error = new ErrorMessageException(limit.getErrorCode(), msg, limit);
                    }
                    context.fail(error);
                    throw error;
                }
            }
            context.fail(e);
            throw e;
        }
        return true;
    }

    protected abstract String analysisType();

    protected abstract void doHandle(PreInitContext context) throws IOException;

    protected final ErrorMessageException sqlAnalysisError(AntlerSyntaxException error) {
        return new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_ANALYSIS_LINE_ERROR.name(), Math.max(1, error.getLine()), error.getMessage()));
    }
}
