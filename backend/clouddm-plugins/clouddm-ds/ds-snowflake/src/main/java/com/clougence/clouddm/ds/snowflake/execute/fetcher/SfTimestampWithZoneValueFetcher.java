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
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import com.clougence.clouddm.dsfamily.execute.fetcher.DateTimeWithZoneValueFetcher;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContext;

/**
 * Reads Snowflake TIMESTAMP_TZ and TIMESTAMP_LTZ values preserving both nanoseconds and timezone offset.
 * Uses reflection on {@code toZonedDateTime()} to stay compatible with both Snowflake JDBC 3.x and 4.x packages.
 */
public class SfTimestampWithZoneValueFetcher extends DateTimeWithZoneValueFetcher {

    @Override
    public OffsetDateTime getDateTimeZ(String columnName, ResultSet rs, ValueFetcherContext ctx) throws SQLException {
        Object value = rs.getObject(columnName);
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime;
        }
        if (value instanceof ZonedDateTime zonedDateTime) {
            return zonedDateTime.toOffsetDateTime();
        }

        ZonedDateTime sfZdt = tryToZonedDateTime(value);
        if (sfZdt != null) {
            return sfZdt.toOffsetDateTime();
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant().atOffset(ZoneOffset.UTC);
        }
        return super.getDateTimeZ(columnName, rs, ctx);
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
