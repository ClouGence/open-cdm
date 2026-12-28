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
package com.clougence.clouddm.ds.snowflake.definition.ui.exception;

import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.dsfamily.definition.ui.exception.AbstractDetermineExceptionSpi;
import com.clougence.clouddm.sdk.ui.exception.ConnectionExceptionType;

public class SfDetermineExceptionSpi extends AbstractDetermineExceptionSpi {

    private static final List<String> SF_CONNECT_ERROR_MESSAGES;
    private static final List<String> SF_AUTH_ERROR_MESSAGES;

    static {
        SF_CONNECT_ERROR_MESSAGES = new ArrayList<>(BASIC_CONNECT_ERROR_MESSAGES);
        SF_CONNECT_ERROR_MESSAGES.add("JDBC driver encountered communication error");
        SF_CONNECT_ERROR_MESSAGES.add("is not allowed to access Snowflake");
        SF_CONNECT_ERROR_MESSAGES.add("Network policy");
        SF_CONNECT_ERROR_MESSAGES.add("HTTP status=403");
        SF_CONNECT_ERROR_MESSAGES.add("HTTP status=404");

        SF_AUTH_ERROR_MESSAGES = new ArrayList<>(BASIC_AUTH_ERROR_MESSAGES);
        SF_AUTH_ERROR_MESSAGES.add("Incorrect username or password was specified");
        SF_AUTH_ERROR_MESSAGES.add("Programmatic access token is invalid");
        SF_AUTH_ERROR_MESSAGES.add("JWT token is invalid");
        SF_AUTH_ERROR_MESSAGES.add("Private key provided is invalid");
        SF_AUTH_ERROR_MESSAGES.add("User is disabled");
        SF_AUTH_ERROR_MESSAGES.add("does not exist or not authorized");
        SF_AUTH_ERROR_MESSAGES.add("authentication failed");
    }

    @Override
    protected List<String> getConnectionExceptionMessage() { return SF_CONNECT_ERROR_MESSAGES; }

    @Override
    protected List<String> getAuthenticationExceptionMessage() { return SF_AUTH_ERROR_MESSAGES; }

    @Override
    public ConnectionExceptionType checkExceptionType(Throwable error) {
        if (error == null) {
            return ConnectionExceptionType.Other;
        }

        ConnectionExceptionType type = super.checkExceptionType(error);
        if (type != ConnectionExceptionType.Other) {
            return type;
        }

        return super.checkExceptionType(error.getCause());
    }
}
