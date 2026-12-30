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
package com.clougence.clouddm.sdk.sql.value;

import static com.clougence.clouddm.base.metadata.ds.DataSourceType.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;

public class MySqlValueHandler extends ValueHandler {

    private static final Set<DataSourceType> BIT_TYPES  = EnumSet.of(MySQL, MariaDB, TiDB, PolarDbMySQL, PolarDbX, OceanBase);

    private static final Pattern             BIT_STRING = Pattern.compile("[01]{1,64}");

    public MySqlValueHandler(DataSourceType dsType){
        super(dsType);
    }

    @Override
    protected boolean usesBackslashEscapes() {
        return true;
    }

    @Override
    public Object convertImportValue(String type, Object value) {
        String text = value.toString();
        if ("BIT".equals(type) && text.length() > 1 && BIT_STRING.matcher(text).matches()) {
            return new BigDecimal(new BigInteger(text, 2));
        }

        if (("TIME".equals(type) || "TIME WITHOUT TIME ZONE".equals(type))
            && text.matches("-?(?:[0-7][0-9]{2}|8[0-2][0-9]|83[0-8]|[0-9]{2}):[0-5][0-9]:[0-5][0-9](?:[.][0-9]{1,6})?")) {
            return text;
        }
        return null;
    }

    @Override
    public String fmtLiteral(byte type, String data, String columnType) throws IOException {
        if (!"BIT".equalsIgnoreCase(columnType) || !BIT_TYPES.contains(dsType)) {
            return super.fmtLiteral(type, data, columnType);
        }

        if (!BIT_STRING.matcher(data).matches()) {
            throw new IOException("Invalid MySQL bit string");
        }
        return "b'" + data + "'";
    }
}
