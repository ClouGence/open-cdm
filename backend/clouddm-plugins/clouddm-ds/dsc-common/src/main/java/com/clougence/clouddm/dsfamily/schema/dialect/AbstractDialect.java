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
package com.clougence.clouddm.dsfamily.schema.dialect;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import com.clougence.clouddm.sdk.sql.value.SqlLiterals;
import com.clougence.schema.dialect.Dialect;
import com.clougence.utils.ResourcesUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.IOUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * Base SQLDialect implementation.
 *
 * @version : 2020-10-31
 * @author 赵永春 (zyc@hasor.net)
 */
@Slf4j
public abstract class AbstractDialect implements Dialect {

    private Set<String> firstCharKeywords;

    private char[]      containsCharKeywords;

    private Set<String> keyWords;

    @Override
    public int maxArg() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean supportsMultiRowInsert() {
        return true;
    }

    @Override
    public final Set<String> keywords() {
        if (this.keyWords == null) {
            synchronized (this) {
                if (this.keyWords != null) {
                    return this.keyWords;
                }
                Set<String> keyWords = new HashSet<>();
                String keyWordsResource = keyWordsResource();
                if (StringUtils.isNotBlank(keyWordsResource)) {
                    try {
                        InputStream inputStream = ResourcesUtils.getResourceAsStream(keyWordsResource);
                        if (inputStream != null) {
                            List<String> strings = IOUtils.readLines(inputStream, StandardCharsets.UTF_8);
                            for (String term : strings) {
                                term = term.trim().toUpperCase();
                                if (!StringUtils.isBlank(term) && term.charAt(0) != '#') {
                                    keyWords.add(term);
                                }
                            }
                        }
                    } catch (Exception e) {
                        log.error("Loading keywords from {} failed.", keyWordsResource, e);
                    }
                }

                this.keyWords = keyWords;
            }
        }
        return this.keyWords;
    }

    protected final Set<String> firstCharKeywords() {
        if (this.firstCharKeywords == null) {
            synchronized (this) {
                if (this.firstCharKeywords != null) {
                    return this.firstCharKeywords;
                }
                Set<String> firstCharKeywords = new HashSet<>();
                firstCharKeywords.addAll(Arrays.asList("!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "-", "=", "+", "~", "`", " "));
                firstCharKeywords.addAll(Arrays.asList("{", "}", "[", "]", "\\", "|", ";", ":", "\"", "'", ",", "<", ".", ">", "/", "?"));
                firstCharKeywords.addAll(Arrays.asList("0", "1", "2", "3", "4", "5", "6", "7", "8", "9"));
                this.firstCharKeywords = firstCharKeywords;
            }
        }
        return this.firstCharKeywords;
    }

    protected final char[] containsCharKeywords() {
        if (this.containsCharKeywords == null) {
            synchronized (this) {
                if (this.containsCharKeywords != null) {
                    return this.containsCharKeywords;
                }
                List<String> firstCharKeywords = new ArrayList<>();
                firstCharKeywords.addAll(Arrays.asList("!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "-", "=", "+", "~", "`", " "));
                firstCharKeywords.addAll(Arrays.asList("{", "}", "[", "]", "\\", "|", ";", ":", "\"", "'", ",", "<", ".", ">", "/", "?"));

                char[] result = new char[firstCharKeywords.size()];
                for (int i = 0; i < firstCharKeywords.size(); i++) {
                    result[i] = firstCharKeywords.get(i).charAt(0);
                }
                this.containsCharKeywords = result;
            }
        }
        return this.containsCharKeywords;
    }

    protected abstract String keyWordsResource();

    public String fmtName(boolean useQualifier, String fmtString) {
        if (fmtString == null) {
            return null;
        }
        if (this.keywords().contains(fmtString.toUpperCase()) || fmtString.contains(" ")) {
            useQualifier = true;
        }
        if (!useQualifier && !fmtString.isEmpty()) {
            useQualifier = firstCharKeywords().contains(String.valueOf(fmtString.charAt(0)));
        }
        if (!useQualifier && !fmtString.isEmpty()) {
            useQualifier = StringUtils.containsAny(fmtString, containsCharKeywords());
        }

        String leftQualifier = useQualifier ? leftQualifier() : "";
        String rightQualifier = useQualifier ? rightQualifier() : "";
        return leftQualifier + fmtNameValue(useQualifier, fmtString) + rightQualifier;
    }

    @Override
    public String fmtValue(String value) {
        return SqlLiterals.quote(value);
    }

    protected String fmtNameValue(boolean useQualifier, String fmtString) {
        if (useQualifier && ("\"".equals(rightQualifier()) || "`".equals(rightQualifier()))) {
            String quote = rightQualifier();
            return fmtString.replace(quote, quote + quote);
        }
        return fmtString;
    }

    @Override
    public String fmtTableName(List<String> levels, String table) {
        return fmtTableName(true, null, levels.get(levels.size() - 1), table);
    }

    @Override
    public String fmtTableName(boolean useDelimited, String catalog, String schema, String table) {
        StringBuilder sqlBuilder = new StringBuilder();
        if (StringUtils.isNotBlank(catalog)) {
            sqlBuilder.append(fmtName(useDelimited, catalog));
            sqlBuilder.append(".");
        }
        if (StringUtils.isNotBlank(schema)) {
            sqlBuilder.append(fmtName(useDelimited, schema));
            sqlBuilder.append(".");
        }
        sqlBuilder.append(fmtName(useDelimited, table));

        return sqlBuilder.toString();
    }

    protected String defaultQualifier() {
        return "";
    }

    public String leftQualifier() {
        return this.defaultQualifier();
    }

    public String rightQualifier() {
        return this.defaultQualifier();
    }
}
