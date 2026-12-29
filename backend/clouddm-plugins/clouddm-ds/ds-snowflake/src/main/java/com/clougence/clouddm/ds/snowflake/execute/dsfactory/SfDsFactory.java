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
package com.clougence.clouddm.ds.snowflake.execute.dsfactory;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Driver;
import java.util.Base64;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.ds.snowflake.dsconf.SfAuthType;
import com.clougence.clouddm.ds.snowflake.dsconf.SfResultFormat;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.drivers.DsConfigKeys;
import com.clougence.drivers.DsFactory;
import com.clougence.drivers.DsObject;
import com.clougence.utils.StringUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class SfDsFactory implements DsFactory<Connection> {

    private static final String  SNOWFLAKE_DRIVER_CLASS        = "net.snowflake.client.jdbc.SnowflakeDriver";
    private static final String  JDBC_PREFIX                   = "jdbc:snowflake://";
    private static final int     DEFAULT_PORT                  = 443;
    private static final int     DEFAULT_LOGIN_TIMEOUT_SEC     = 30;
    private static final int     DEFAULT_NETWORK_TIMEOUT_SEC   = 60;
    private static final int     DEFAULT_STATEMENT_TIMEOUT_SEC = 300;
    private static final int     MAX_TIMEOUT_SEC               = Integer.MAX_VALUE / 1000;
    private static final Pattern PEM_BLOCK_PATTERN             = Pattern.compile("(-----BEGIN [^-]+-----)(.*?)(-----END [^-]+-----)", Pattern.DOTALL);

    @Override
    public DsObject<Connection> create(Properties dsConfig) throws Exception {
        String id = dsConfig.getProperty(DsConfigKeys.ID.getConfigKey());
        Connection connection = null;
        try {
            String jdbcUrl = buildJdbcUrl(dsConfig);
            SfAuthType authType = resolveAuthType(dsConfig);
            String resultFormat = resolveResultFormat(dsConfig);
            Properties props = connectionProperties(dsConfig, authType, resultFormat);

            log.info("Create Snowflake connection, instanceId={}, authType={}, resultFormat={}", id, authType, resultFormat);
            Class<?> driverClass = SfDsFactory.class.getClassLoader().loadClass(SNOWFLAKE_DRIVER_CLASS);
            Driver driver = (Driver) driverClass.getDeclaredConstructor().newInstance();
            connection = driver.connect(jdbcUrl, props);
            if (connection == null) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_URL_ERROR);
            }

            String autoCommit = dsConfig.getProperty(DsConfigKeys.AUTO_COMMIT.getConfigKey());
            if (StringUtils.isNotBlank(autoCommit)) {
                connection.setAutoCommit(Boolean.parseBoolean(autoCommit));
            }
            return new DsObject<>(dsConfig, connection, this);
        } catch (Exception e) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (Exception closeError) {
                    e.addSuppressed(closeError);
                }
            }

            log.error("Create Snowflake connection failed, instanceId=" + id, e);
            if (e instanceof ThirdPartyApiException apiException) {
                throw apiException;
            }
            throw ThirdPartyApiException.as().with(e);
        }
    }

    protected String buildJdbcUrl(Properties dsConfig) {
        String customUrl = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.CUSTOM_URL.getConfigKey()));
        if (customUrl != null && Boolean.parseBoolean(dsConfig.getProperty(DataSourceConfig.Fields.sshProxyEnabled))) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_URL_SSH_ERROR);
        }

        String rawUrl;
        if (customUrl != null) {
            rawUrl = customUrl;
        } else {
            String host = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.HOST.getConfigKey()));
            if (host == null) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_URL_ERROR);
            }
            rawUrl = JDBC_PREFIX + host;
        }

        // Keep credentials and parameters in Properties so URLs never carry secrets.
        URI endpoint;
        try {
            if (!rawUrl.startsWith(JDBC_PREFIX)) {
                throw new IllegalArgumentException("Snowflake URL must start with " + JDBC_PREFIX);
            }
            endpoint = URI.create(rawUrl.substring(5));
        } catch (IllegalArgumentException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_URL_ERROR);
        }

        if (endpoint.getHost() == null || endpoint.getUserInfo() != null || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null
            || !(endpoint.getPath().isEmpty() || endpoint.getPath().equals("/")) || endpoint.getPort() == 0 || endpoint.getPort() > 65535) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_URL_ERROR);
        }

        int port = endpoint.getPort();
        if (port == -1) {
            port = DEFAULT_PORT;
        }
        return JDBC_PREFIX + endpoint.getHost() + ":" + port + "/";
    }

    protected Properties connectionProperties(Properties dsConfig, SfAuthType authType, String resultFormat) {
        Properties props = new Properties();
        props.putAll(dsConfig);
        props.remove(DataSourceConfig.Fields.sshProxyEnabled);
        for (DsConfigKeys confKey : DsConfigKeys.values()) {
            props.remove(confKey.getConfigKey());
        }

        applyAuthProperties(dsConfig, authType, props);

        String database = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.DEFAULT_DATABASE.getConfigKey()));
        String schema = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.DEFAULT_SCHEMA.getConfigKey()));
        String warehouse = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.SF_WAREHOUSE.getConfigKey()));
        String role = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.SF_ROLE.getConfigKey()));
        String clientName = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.CLIENT_NAME.getConfigKey()));
        String clientTimeZone = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.CLIENT_TIME_ZONE.getConfigKey()));

        if (database != null) {
            props.setProperty("db", database);
        }
        if (schema != null) {
            props.setProperty("schema", schema);
        }
        if (warehouse != null) {
            props.setProperty("warehouse", warehouse);
        }
        if (role != null) {
            props.setProperty("role", role);
        }
        if (clientTimeZone != null) {
            props.setProperty("timezone", clientTimeZone);
        }
        if (clientName != null) {
            props.setProperty("application", clientName);
        } else {
            props.setProperty("application", "CloudDM");
        }

        int loginTimeoutSec = parseLoginTimeoutSec(dsConfig.getProperty(DsConfigKeys.LOGIN_TIMEOUT_MS.getConfigKey()));
        int networkTimeoutSec = parseSeconds(dsConfig.getProperty(DsConfigKeys.SO_TIMEOUT_SEC.getConfigKey()), DEFAULT_NETWORK_TIMEOUT_SEC);
        int statementTimeoutSec = parseSeconds(dsConfig.getProperty(DsConfigKeys.SF_STATEMENT_TIMEOUT_SEC.getConfigKey()), DEFAULT_STATEMENT_TIMEOUT_SEC);

        props.setProperty("ssl", "on");
        props.setProperty("loginTimeout", Integer.toString(loginTimeoutSec));
        props.setProperty("networkTimeout", Integer.toString(networkTimeoutSec * 1000));
        if (statementTimeoutSec > 0) {
            props.setProperty("STATEMENT_TIMEOUT_IN_SECONDS", Integer.toString(statementTimeoutSec));
        }
        // Prevent orphaned queries from burning warehouse credits after client disconnect.
        props.setProperty("ABORT_DETACHED_QUERY", "true");
        // Skip cloud IMDS probing (169.254.169.254 / metadata.google.internal) during login.
        props.setProperty("disablePlatformDetection", "true");
        props.setProperty("platformDetectionTimeoutMs", "0");
        props.setProperty("JDBC_QUERY_RESULT_FORMAT", resultFormat);
        return props;
    }

    private void applyAuthProperties(Properties dsConfig, SfAuthType authType, Properties props) {
        String username = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.USER.getConfigKey()));
        if (username == null) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
        }
        props.setProperty("user", username);

        if (authType == SfAuthType.PAT) {
            String token = StringUtils.trimToNull(dsConfig.getProperty(DsConfigKeys.PASSWORD.getConfigKey()));
            if (token == null) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
            }
            props.setProperty("authenticator", "PROGRAMMATIC_ACCESS_TOKEN");
            props.setProperty("token", token);
            return;
        }

        if (authType == SfAuthType.KEY_PAIR) {
            String rawKey = dsConfig.getProperty(DsConfigKeys.SF_PRIVATE_KEY.getConfigKey());
            String passphrase = dsConfig.getProperty(DsConfigKeys.SF_PRIVATE_KEY_PASSPHRASE.getConfigKey());
            boolean hasPassphrase = StringUtils.isNotBlank(passphrase);
            String normalizedKey = normalizePrivateKeyBase64(rawKey, hasPassphrase);
            props.setProperty("authenticator", "SNOWFLAKE_JWT");
            props.setProperty("private_key_base64", normalizedKey);
            if (hasPassphrase) {
                props.setProperty("private_key_file_pwd", passphrase);
            } else if (isEncryptedPemBase64(normalizedKey)) {
                // Support PKCS#8 encrypted keys created with an empty passphrase.
                props.setProperty("private_key_file_pwd", "");
            }
            return;
        }

        String password = dsConfig.getProperty(DsConfigKeys.PASSWORD.getConfigKey());
        if (StringUtils.isBlank(password)) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
        }
        props.setProperty("password", password);
    }

    /**
     * Snowflake JDBC's {@code private_key_base64} decodes to full PEM file bytes (same as {@code private_key_file}).
     * Accepts raw PEM text, already Base64-encoded PEM, or bare Base64 PKCS#8 DER.
     */
    protected static String normalizePrivateKeyBase64(String rawKey, boolean encrypted) {
        if (StringUtils.isBlank(rawKey)) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        String trimmed = rawKey.trim();
        if (trimmed.contains("-----BEGIN ")) {
            return encodePemToBase64(trimmed);
        }

        String compact = trimmed.replaceAll("\\s+", "");
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        if (decoded.length == 0) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        String decodedText = new String(decoded, StandardCharsets.UTF_8).trim();
        if (decodedText.startsWith("-----BEGIN ") && decodedText.contains("-----END ")) {
            return encodePemToBase64(decodedText);
        }

        String header = "-----BEGIN PRIVATE KEY-----";
        String footer = "-----END PRIVATE KEY-----";
        if (encrypted) {
            header = "-----BEGIN ENCRYPTED PRIVATE KEY-----";
            footer = "-----END ENCRYPTED PRIVATE KEY-----";
        }

        String wrappedPem = buildPem(header, compact, footer);
        return Base64.getEncoder().encodeToString(wrappedPem.getBytes(StandardCharsets.UTF_8));
    }

    private static String encodePemToBase64(String pemText) {
        Matcher matcher = PEM_BLOCK_PATTERN.matcher(pemText.trim());
        if (!matcher.matches()) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        String header = matcher.group(1).trim();
        String compactBody = matcher.group(2).replaceAll("\\s+", "");
        String footer = matcher.group(3).trim();
        String beginLabel = header.substring("-----BEGIN ".length(), header.length() - "-----".length()).trim();
        String endLabel = footer.substring("-----END ".length(), footer.length() - "-----".length()).trim();
        if (beginLabel.isEmpty() || !beginLabel.equals(endLabel) || compactBody.isEmpty()) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        try {
            byte[] der = Base64.getDecoder().decode(compactBody);
            if (der.length == 0) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
            }
        } catch (IllegalArgumentException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_ERROR);
        }

        String normalizedPem = buildPem(header, compactBody, footer);
        return Base64.getEncoder().encodeToString(normalizedPem.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isEncryptedPemBase64(String normalizedBase64Pem) {
        String pem = new String(Base64.getDecoder().decode(normalizedBase64Pem), StandardCharsets.UTF_8);
        return pem.startsWith("-----BEGIN ENCRYPTED PRIVATE KEY-----");
    }

    private static String buildPem(String header, String base64Body, String footer) {
        StringBuilder pem = new StringBuilder(header.length() + base64Body.length() + footer.length() + 64);
        pem.append(header).append('\n');
        for (int i = 0; i < base64Body.length(); i += 64) {
            int end = Math.min(i + 64, base64Body.length());
            pem.append(base64Body, i, end).append('\n');
        }
        pem.append(footer).append('\n');
        return pem.toString();
    }

    private static SfAuthType resolveAuthType(Properties dsConfig) {
        SfAuthType authType = SfAuthType.parse(dsConfig.getProperty(DsConfigKeys.SF_AUTH_TYPE.getConfigKey()));
        if (authType == null) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
        }
        return authType;
    }

    private static String resolveResultFormat(Properties dsConfig) {
        SfResultFormat format = SfResultFormat.parse(dsConfig.getProperty(DsConfigKeys.SF_RESULT_FORMAT.getConfigKey()));
        if (format == null || format == SfResultFormat.AUTO) {
            boolean nioOpened = ByteBuffer.class.getModule().isOpen("java.nio", SfDsFactory.class.getModule());
            if (nioOpened) {
                return SfResultFormat.ARROW.name();
            }
            return SfResultFormat.JSON.name();
        }
        return format.name();
    }

    private static int parseLoginTimeoutSec(String rawMillis) {
        if (StringUtils.isBlank(rawMillis)) {
            return DEFAULT_LOGIN_TIMEOUT_SEC;
        }

        try {
            long millis = Long.parseLong(rawMillis.trim());
            if (millis < 0 || millis > Integer.MAX_VALUE) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
            }
            return (int) (millis / 1000L);
        } catch (NumberFormatException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
        }
    }

    private static int parseSeconds(String rawSeconds, int defaultValue) {
        if (StringUtils.isBlank(rawSeconds)) {
            return defaultValue;
        }

        try {
            int seconds = Integer.parseInt(rawSeconds.trim());
            if (seconds < 0 || seconds > MAX_TIMEOUT_SEC) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
            }
            return seconds;
        } catch (NumberFormatException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
        }
    }
}
