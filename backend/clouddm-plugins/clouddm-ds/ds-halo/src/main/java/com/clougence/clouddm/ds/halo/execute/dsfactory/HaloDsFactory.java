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
package com.clougence.clouddm.ds.halo.execute.dsfactory;

import com.clougence.drivers.DsConfigKeys;
import com.clougence.drivers.DsFactory;
import com.clougence.drivers.DsObject;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.HostAndPort;
import com.clougence.utils.StringUtils;
import com.halo.Driver;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

@Slf4j
public class HaloDsFactory implements DsFactory<Connection> {

    private static final char[] TIME_ZONE_INJECT_CHAR = new char[] { ' ', ';', '\'' };

    @Override
    public DsObject<Connection> create(Properties dsConfig) throws SQLException {
        Properties props = new Properties();
        props.putAll(dsConfig);
        for (DsConfigKeys confKey : DsConfigKeys.values()) {
            props.remove(confKey.getConfigKey());
        }

        String id = dsConfig.getProperty(DsConfigKeys.ID.getConfigKey());
        String username = dsConfig.getProperty(DsConfigKeys.USER.getConfigKey());
        String password = dsConfig.getProperty(DsConfigKeys.PASSWORD.getConfigKey());
        String connTimeoutMs = dsConfig.getProperty(DsConfigKeys.CONNECT_TIMEOUT_MS.getConfigKey());
        String soTimeoutSec = dsConfig.getProperty(DsConfigKeys.SO_TIMEOUT_SEC.getConfigKey());
        String defaultSchema = dsConfig.getProperty(DsConfigKeys.DEFAULT_SCHEMA.getConfigKey());
        String clientTimeZone = dsConfig.getProperty(DsConfigKeys.CLIENT_TIME_ZONE.getConfigKey());
        String autoCommit = dsConfig.getProperty(DsConfigKeys.AUTO_COMMIT.getConfigKey());

        if (StringUtils.isNotBlank(props.getProperty("sslrootcert")) && StringUtils.isBlank(props.getProperty("sslfactory"))) {
            props.put("sslfactory", "com.halo.ssl.LibPQFactory");
        }
        if (StringUtils.isNotBlank(username)) {
            props.put("user", username);
        }
        if (StringUtils.isNotBlank(password)) {
            props.put("password", password);
        }
        if (StringUtils.isNotBlank(connTimeoutMs)) {
            props.put("connectTimeout", (Long.parseLong(connTimeoutMs) / 1000)); // sec
        }
        if (StringUtils.isNotBlank(soTimeoutSec)) {
            props.put("socketTimeout", Long.parseLong(soTimeoutSec)); // sec
        }
        if (StringUtils.isNotBlank(defaultSchema)) {
            props.put("currentSchema", defaultSchema);
        }

        String jdbcUrl = buildJdbcUrl(dsConfig);
        log.info("create connection instanceID(Halo)={}, jdbcUrl={}, sslmode={}, sslrootcert={}, sslcert={}, sslkey={}, sslfactory={}", id, jdbcUrl, props
            .getProperty("sslmode"), StringUtils.isNotBlank(props.getProperty("sslrootcert")), //
                StringUtils.isNotBlank(props.getProperty("sslcert")), StringUtils.isNotBlank(props.getProperty("sslkey")), props.getProperty("sslfactory"));
        try {
            Connection haloConnect = new Driver().connect(jdbcUrl, props);
            if (haloConnect == null) {
                throw new SQLException("Halo JDBC driver rejected the configured URL.");
            }

            if (StringUtils.isNotBlank(clientTimeZone) && !StringUtils.containsAny(clientTimeZone, TIME_ZONE_INJECT_CHAR)) {
                String exec = "set time zone '" + clientTimeZone + "'";
                try (Statement ps = haloConnect.createStatement()) {
                    ps.execute(exec);
                } catch (SQLException e) {
                    log.error("create connection applyProps failed '" + exec + "'", e);
                }
            }
            if (StringUtils.isNotBlank(autoCommit)) {
                if (StringUtils.equalsIgnoreCase("false", autoCommit)) {
                    haloConnect.setAutoCommit(false);
                } else {
                    haloConnect.setAutoCommit(true);
                }
            }

            return new DsObject<>(dsConfig, haloConnect, this);
        } catch (Exception e) {
            log.error("create connection instanceID(Halo)=" + id + " ,jdbcUrl= " + jdbcUrl + ", error:" + e.getMessage(), e);
            String rootCauseMessage = ExceptionUtils.getRootCauseMessage(e);
            String errorMessage = e.getMessage();
            if (StringUtils.contains(rootCauseMessage, "insecure permissions") || StringUtils.contains(errorMessage, "insecure permissions")) {
                throw new SQLException("SSL client key file permissions are insecure.");
            }
            if (StringUtils.contains(rootCauseMessage, "extra data at the end") || StringUtils.contains(errorMessage, "Could not read SSL key file")) {
                throw new SQLException("Invalid SSL client key format.");
            }
            throw e;
        }
    }

    protected String buildJdbcUrl(Properties dsConfig) {
        String jdbcURL = dsConfig.getProperty(DsConfigKeys.CUSTOM_URL.getConfigKey());
        if (StringUtils.isNotBlank(jdbcURL)) {
            return jdbcURL;
        }

        String host = dsConfig.getProperty(DsConfigKeys.HOST.getConfigKey());
        String defaultCatalog = dsConfig.getProperty(DsConfigKeys.DEFAULT_DATABASE.getConfigKey());
        if (StringUtils.isBlank(defaultCatalog)) {
            defaultCatalog = "halo0root";
        }

        HostAndPort address = HostAndPort.parse(host, 1921);
        return String.format("jdbc:halo://%s:%s/%s", address.formatHost(), address.getPort(), defaultCatalog);
    }
}
