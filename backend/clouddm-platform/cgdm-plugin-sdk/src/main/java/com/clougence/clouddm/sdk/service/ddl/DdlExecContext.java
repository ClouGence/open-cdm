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
package com.clougence.clouddm.sdk.service.ddl;

import java.util.Map;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;

import lombok.Getter;
import lombok.Setter;

/**
 * One ticket statement to run through a {@link DdlExecSpi}, together with the target database it belongs to.
 */
@Getter
@Setter
public class DdlExecContext {

    private DataSourceConfig    dsConfig;

    private String              database;

    private String              schema;

    private String              execSql;

    private boolean             repeatedTarget;

    private String              languageTag;

    private String              workDir;

    private Map<String, Object> options;

    private DdlExecSqlRunner    sqlRunner;
}
