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
package com.clougence.clouddm.file.convert.sql.ds;

import java.time.format.DateTimeParseException;

import com.clougence.adapter.snowflake.SfSqlValues;
import com.clougence.adapter.snowflake.SfTypes;
import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.utils.StringUtils;

/** Snowflake SQL value formatter for SQL INSERT export. */
public class SnowflakeValueHandler implements SqlValueHandler {

    public static final SnowflakeValueHandler HANDLER = new SnowflakeValueHandler();

    @Override
    public String literal(byte type, String data, ColMetaData colMeta) {
        SfTypes sfType = resolveSnowflakeType(colMeta);
        if (sfType != null) {
            return formatBySnowflakeType(sfType, colMeta, type, data);
        }

        SfTypes fallbackType = resolveByResultType(type);
        try {
            return SfSqlValues.literal(fallbackType, data);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw ThirdPartyApiException.as().with(e);
        }
    }

    public static SfTypes resolveSnowflakeType(ColMetaData colMeta) {
        if (colMeta == null || StringUtils.isBlank(colMeta.getColumnType())) {
            return null;
        }
        try {
            return SfTypes.valueOfCode(colMeta.getColumnType());
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String formatBySnowflakeType(SfTypes sfType, ColMetaData colMeta, byte resultType, String data) {
        if (sfType == SfTypes.VECTOR) {
            return formatVectorOrQuote(colMeta, data);
        }

        try {
            return SfSqlValues.literal(sfType, data);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            if (resultType == ResultType.String && sfType != SfTypes.VARCHAR) {
                return SfSqlValues.quoteString(data);
            }
            throw ThirdPartyApiException.as().with(e);
        }
    }

    private static String formatVectorOrQuote(ColMetaData colMeta, String data) {
        String rawType = colMeta == null ? null : colMeta.getColumnType();
        if (StringUtils.isNotBlank(rawType)) {
            int open = rawType.indexOf('(');
            int close = rawType.lastIndexOf(')');
            if (open > 0 && close > open) {
                String[] parts = rawType.substring(open + 1, close).split(",");
                if (parts.length == 2) {
                    try {
                        int dim = Integer.parseInt(parts[1].trim());
                        return SfSqlValues.vectorLiteral(data, parts[0].trim(), dim);
                    } catch (IllegalArgumentException ignored) {
                        return SfSqlValues.quoteString(data);
                    }
                }
            }
        }
        return SfSqlValues.quoteString(data);
    }

    private static SfTypes resolveByResultType(byte resultType) {
        return switch (resultType) {
            case ResultType.Boolean -> SfTypes.BOOLEAN;
            case ResultType.Byte, ResultType.Short, ResultType.Integer, ResultType.Long, ResultType.BigInteger, ResultType.BigDecimal -> SfTypes.NUMBER;
            case ResultType.Float, ResultType.Double -> SfTypes.FLOAT;
            case ResultType.Date -> SfTypes.DATE;
            case ResultType.Time, ResultType.TimeZ -> SfTypes.TIME;
            case ResultType.DateTime -> SfTypes.TIMESTAMP_NTZ;
            case ResultType.DateTimeZ -> SfTypes.TIMESTAMP_TZ;
            case ResultType.Bytes -> SfTypes.BINARY;
            case ResultType.String, ResultType.JsonDoc, ResultType.Code -> SfTypes.VARCHAR;
            default -> throw ThirdPartyApiException.as().with(new IllegalArgumentException("Unsupported Snowflake SQL export value type"));
        };
    }
}
