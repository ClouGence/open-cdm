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
package com.clougence.clouddm.init;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

import com.clougence.clouddm.console.web.component.approval.impl.CustomApprovalConfigServiceImpl;
import com.clougence.clouddm.console.web.component.auth.impl.DmAuthLabelServiceImpl;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.session.SessionConfig;
import com.clougence.clouddm.console.web.global.session.SessionServiceImpl;
import com.clougence.clouddm.console.web.service.envparam.DmEnvParamServiceImpl;
import com.clougence.clouddm.console.web.service.login.LoginMFAServiceImpl;
import com.clougence.clouddm.console.web.service.sdk.ConsoleCacheServiceImpl;
import com.clougence.clouddm.console.web.service.sdk.ConsolePluginConfigServiceImpl;
import com.clougence.clouddm.console.web.service.security.CheckRulesServiceImpl;
import com.clougence.clouddm.init.constant.I18nInitFieldKeys;
import com.clougence.rdp.service.impl.*;

/**
 * Temporary non-web Spring container used during initialization tasks.
 * It lets Flyway migrations and fix tasks reuse the same Spring configuration outside the main web application.
 */
@SpringBootApplication(excludeName = "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration")
@ComponentScan(basePackages = { "com.clougence.clouddm.init.component.flyway",//
                                "com.clougence.clouddm.init.component.fixtasks",//
                                "com.clougence.clouddm.console.web.component.config",//
                                "com.clougence.clouddm.base",//
                                "com.clougence.clouddm.platform",//
                                "com.clougence.clouddm.sdk",//
                                "com.clougence.clouddm.api" })
@Import({ DmAuthLabelServiceImpl.class,//
          DmEnvParamServiceImpl.class,//
          CustomApprovalConfigServiceImpl.class,//
          LoginMFAServiceImpl.class,//
          ConsoleClusterService.class,//
          SessionConfig.class,//
          SessionServiceImpl.class,//
          CheckRulesServiceImpl.class,//
          ConsoleCacheServiceImpl.class,//
          ConsolePluginConfigServiceImpl.class,//
          ConfigServiceImpl.class,//
          RdpNotifyServiceImpl.class,//
          RdpUserServiceImpl.class,//
          RdpVerifyServiceImpl.class,//
          RdpRoleServiceImpl.class })
public class InitTaskApplication {

    @Bean
    public CommandLineRunner initTaskI18nResources() {
        return args -> DmI18nUtils.loadResources(I18nInitFieldKeys.class);
    }
}
