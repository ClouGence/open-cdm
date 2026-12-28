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
package com.clougence.clouddm.ds.snowflake.execute.fetcher;

import java.lang.reflect.Method;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import com.clougence.clouddm.dsfamily.execute.fetcher.TimeValueFetcher;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContext;

/**
 * Reads Snowflake TIME(0..9) values without dropping sub-second precision.
 * Snowflake JDBC does not support {@code getObject(col, LocalTime.class)} and {@code java.sql.Time#toLocalTime()}
 * truncates fractional seconds; {@code getTimestamp(col)} preserves full nanoseconds on Snowflake JDBC 3.x/4.x.
 */
public class SfTimeValueFetcher extends TimeValueFetcher {

    @Override
    public LocalTime getTime(String columnName, ResultSet rs, ValueFetcherContext ctx) throws SQLException {
        try {
            Timestamp ts = rs.getTimestamp(columnName);
            if (ts == null) {
                return null;
            }

            ZonedDateTime zdt = tryToZonedDateTime(ts);
            if (zdt != null) {
                return zdt.toLocalTime();
            }
            return ts.toLocalDateTime().toLocalTime();
        } catch (SQLException ignored) {
            Time time = rs.getTime(columnName);
            if (time == null) {
                return null;
            }
            return Instant.ofEpochMilli(time.getTime()).atZone(ZoneId.systemDefault()).toLocalTime();
        }
    }

    private static ZonedDateTime tryToZonedDateTime(Object value) {
        try {
            Method method = value.getClass().getMethod("toZonedDateTime");
            Object result = method.invoke(value);
            if (result instanceof ZonedDateTime zdt) {
                return zdt;
            }
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
        return null;
    }
}
