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
package com.clougence.clouddm.console.web.global.rsocket;

import com.clougence.clouddm.api.common.exception.DmErrorCode;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.exception.SessionLimitException;
import com.clougence.clouddm.comm.RSocketSerialization;
import com.clougence.clouddm.comm.component.RSocketApiProxy;
import com.clougence.clouddm.comm.component.server.RSocketServerSender;
import com.clougence.clouddm.comm.constants.rsocket.RSocketLogNames;
import com.clougence.clouddm.comm.model.RSocketParam;
import com.clougence.clouddm.comm.model.RSocketRespDTO;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.comm.model.RSocketSendType;
import com.clougence.clouddm.comm.util.RSocketRespUtil;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.util.MessageUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;

/**
 * @author wanshao create time is 2021/1/15
 **/
@Slf4j
public class DmServerRSocketApiProxy implements RSocketApiProxy {

    private final Class<?>             rsocketApi;
    private final ApplicationContext   applicationContext;
    private final RSocketSerialization serialization;
    private final ConsoleConfig        config;

    public DmServerRSocketApiProxy(Class<?> rsocketApi, ApplicationContext applicationContext, RSocketSerialization serialization){
        this.rsocketApi = rsocketApi;
        this.applicationContext = applicationContext;
        this.config = applicationContext.getBean(ConsoleConfig.class);
        this.serialization = serialization;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        return sendNonBlockRequest(method, args);
    }

    @SneakyThrows
    private Object sendNonBlockRequest(Method method, Object[] args) {
        String methodFullName = rsocketApi.getName() + "." + method.getName();
        try {
            MDC.put("module", RSocketLogNames.RSOCKET_SEND_RECV_LOG_NAME);
            if (args == null || args.length == 0 || !(args[0] instanceof RSocketSendDTO sendDTO)) {
                throw new UnsupportedOperationException("Api param size is 0 or first parameter type is not " + RSocketSendDTO.class.getSimpleName());
            }
            if (sendDTO.getRSocketSendType() == null) {
                throw new UnsupportedOperationException("RSocket server request's send type can't be null and muse be specified, please check.");
            }
            RSocketRespDTO<?> dto;
            RSocketServerSender rSocketServerSender = applicationContext.getBean(RSocketServerSender.class);
            long atTime = System.currentTimeMillis();
            if (RSocketSendType.SPECIFIED == sendDTO.getRSocketSendType()) {
                dto = rSocketServerSender.requestNonBlock(methodFullName, sendDTO.getWorkerSeqNumber(), args);
            } else {
                dto = rSocketServerSender.requestNonBlock(sendDTO.getClusterId(), methodFullName, args);
            }

            if (RSocketRespUtil.isFailed(dto)) {
                if (DmErrorCode.DS_SESSION_LIMIT.code().equals(dto.getCode()) && dto.getData() != null) {
                    try {
                        throw new SessionLimitException(Integer.parseInt(dto.getData().toString()));
                    } catch (NumberFormatException e) {
                        log.warn("Invalid session limit in worker response, requestId={}", dto.getRequestId(), e);
                    }
                }
                atTime = System.currentTimeMillis() - atTime;
                throw new ErrorMessageException(MessageUtils
                    .getRpcInvokeTimeoutErrorMessage(sendDTO.getRSocketSendType(), sendDTO.getClusterId(), sendDTO.getWorkerIP(), atTime, dto.getMsg(), dto.getRequestId()));
            }

            Type paramJavaType = method.getGenericReturnType();
            String paramJson = String.valueOf(dto.getData());
            RSocketParam obj = JsonUtils.toObj(paramJson, RSocketParam.class);
            return this.serialization.decode(obj.getSerializer(), obj.getData(), paramJavaType);
        } catch (Exception e) {
            MDC.put("module", RSocketLogNames.RSOCKET_SEND_RECV_ERROR_LOG_NAME);
            String errMsg = "Api proxy invoke failed with exception. Invoke method is " + methodFullName;
            if (this.config.isConsoleRsocketPrintArgs()) {
                errMsg += ", args is " + JsonUtils.toJson(args);
            }
            errMsg += ". Root cause is " + ExceptionUtils.getRootCauseMessage(e);

            log.error(errMsg, e);
            throw e;
        } finally {
            MDC.remove("module");
        }
    }

    public static <T> T registerApi(Class<T> rsocketApiInterface, ApplicationContext applicationContext) {
        ClassLoader classLoader = rsocketApiInterface.getClassLoader();
        Class<?>[] interfaces = new Class[] { rsocketApiInterface };
        DmServerRSocketApiProxy proxy = new DmServerRSocketApiProxy(rsocketApiInterface, applicationContext, RSocketSerializationImpl.DEFAULT);
        return (T) Proxy.newProxyInstance(classLoader, interfaces, proxy);
    }
}
