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
package com.clougence.clouddm.sdk.rollback;

import java.io.OutputStream;
import java.sql.Connection;
import java.sql.SQLException;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.Spi;

/** Generates inverse SQL from the source log of one committed execution. */
public interface DataRollbackSpi extends Spi {

    String NAME = "data-rollback";

    /** Return whether the plugin can generate inverse SQL for the source type. */
    boolean supports(DataSourceType type);

    /** Check backup prerequisites on the execution connection before the first write. */
    void precheck(DataSourceConfig config, Connection connection) throws SQLException;

    /** Return one source-specific JSON position without retaining transaction state. */
    String getCheckpoint(Connection connection) throws SQLException;

    /** Write UTF-8 SQL in reverse order. The caller owns both the JDBC connection and the stream, and discards output on failure. */
    RollbackResult generate(RollbackRequest request, Connection connection, OutputStream sql) throws Exception;
}
