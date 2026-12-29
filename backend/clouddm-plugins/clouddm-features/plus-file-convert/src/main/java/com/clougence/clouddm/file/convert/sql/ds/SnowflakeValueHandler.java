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
import com.clougence.clouddm.file.convert.sql.SqlRowData;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.result.EntityType;

/** Snowflake SQL value formatter for SQL INSERT export. */
public class SnowflakeValueHandler implements SqlValueHandler {

    public static final SnowflakeValueHandler HANDLER = new SnowflakeValueHandler();

    @Override
    public void handle(SqlRowData row, String data, int index, ColMetaData colMeta) {
        SfTypes sfType = resolveSnowflakeType(colMeta);
        if (sfType != null) {
            row.getRowData().set(index, formatBySnowflakeType(sfType, colMeta, row.getEntityTypes().get(index), data));
            return;
        }

        SfTypes fallbackType = resolveByEntityType(row.getEntityTypes().get(index));
        try {
            row.getRowData().set(index, SfSqlValues.literal(fallbackType, data));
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

    private static String formatBySnowflakeType(SfTypes sfType, ColMetaData colMeta, byte entityType, String data) {
        if (sfType == SfTypes.VECTOR) {
            return formatVectorOrQuote(colMeta, data);
        }

        try {
            return SfSqlValues.literal(sfType, data);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            // Masked values are switched to EntityType.String by SqlFileFormatConvert#doMask.
            if (entityType == EntityType.String && sfType != SfTypes.VARCHAR) {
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

    private static SfTypes resolveByEntityType(byte entityType) {
        switch (entityType) {
            case EntityType.Boolean:
                return SfTypes.BOOLEAN;
            case EntityType.Byte:
            case EntityType.Short:
            case EntityType.Integer:
            case EntityType.Long:
            case EntityType.BigInteger:
            case EntityType.BigDecimal:
                return SfTypes.NUMBER;
            case EntityType.Float:
            case EntityType.Double:
                return SfTypes.FLOAT;
            case EntityType.Date:
                return SfTypes.DATE;
            case EntityType.Time:
            case EntityType.TimeZ:
                return SfTypes.TIME;
            case EntityType.DateTime:
                return SfTypes.TIMESTAMP_NTZ;
            case EntityType.DateTimeZ:
                return SfTypes.TIMESTAMP_TZ;
            case EntityType.Bytes:
                return SfTypes.BINARY;
            case EntityType.String:
                return SfTypes.VARCHAR;
            default:
                throw ThirdPartyApiException.as().with(new IllegalArgumentException("Unsupported Snowflake SQL export value type"));
        }
    }
}
