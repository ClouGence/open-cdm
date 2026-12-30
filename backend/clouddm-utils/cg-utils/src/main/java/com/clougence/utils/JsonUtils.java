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
package com.clougence.utils;

import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import lombok.SneakyThrows;

/**
 * @author wanshao create time is 2021/1/29
 **/
public class JsonUtils {

    private static final ObjectMapper            OBJECT_MAPPER;

    private static final ObjectMapper            STRICT_OBJECT_MAPPER = JsonMapper.builder() //
        .addModule(new JavaTimeModule()) //
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS) //
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT) //
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES) //
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS) //
        .build();

    private static final Map<Class<?>, JavaType> LIST_TYPE_CACHE      = new java.util.concurrent.ConcurrentHashMap<>();

    private static final Map<Class<?>, JavaType> OBJ_TYPE_CACHE       = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        OBJECT_MAPPER = new ObjectMapper();
        OBJECT_MAPPER.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);
        OBJECT_MAPPER.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // refer to:https://stackoverflow.com/questions/69811740/how-do-i-enable-the-jsr310-support-for-localdate-using-jackson
        OBJECT_MAPPER.registerModule(new JavaTimeModule());
    }

    public static ObjectMapper defaultObjectMapper() {
        return OBJECT_MAPPER;
    }

    @SneakyThrows
    public static String toJson(Object obj) {
        return OBJECT_MAPPER.writeValueAsString(obj);
    }

    @SneakyThrows
    public static <T> T toObj(String jsonStr, Class<T> clz) {
        if (StringUtils.isBlank(jsonStr)) {
            return null;
        }
        return OBJECT_MAPPER.readValue(jsonStr, clz);
    }

    /** Reject unknown properties, trailing tokens and implicit conversions such as strings or fractions to integers. */
    public static <T> T toObjStrict(String jsonStr, Class<T> clz) {
        if (StringUtils.isBlank(jsonStr)) {
            return null;
        }

        try {
            return STRICT_OBJECT_MAPPER.readValue(jsonStr, clz);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON for " + clz.getSimpleName(), e);
        }
    }

    @SneakyThrows
    public static <T> T toObj(String jsonStr, JavaType clz) {
        if (StringUtils.isBlank(jsonStr)) {
            return null;
        }
        return OBJECT_MAPPER.readValue(jsonStr, clz);
    }

    @SneakyThrows
    public static <T> T toList(String jsonStr, TypeReference<T> clz) {
        return OBJECT_MAPPER.readValue(jsonStr, clz);
    }

    @SneakyThrows
    public static <T> List<T> toListUseType(String jsonStr, Class<T> clz) {
        if (StringUtils.isBlank(jsonStr)) {
            return null;
        }

        JavaType javaType;
        if (!LIST_TYPE_CACHE.containsKey(clz)) {
            javaType = OBJECT_MAPPER.getTypeFactory().constructCollectionType(List.class, clz);
            LIST_TYPE_CACHE.put(clz, javaType);
        } else {
            javaType = LIST_TYPE_CACHE.get(clz);
        }
        return OBJECT_MAPPER.readValue(jsonStr, javaType);
    }

    @SneakyThrows
    public static <T> T toObjUseType(String jsonStr, Class<T> clz) {
        JavaType javaType;
        if (!OBJ_TYPE_CACHE.containsKey(clz)) {
            javaType = OBJECT_MAPPER.getTypeFactory().constructType(clz);
            OBJ_TYPE_CACHE.put(clz, javaType);
        } else {
            javaType = OBJ_TYPE_CACHE.get(clz);
        }
        return OBJECT_MAPPER.readValue(jsonStr, javaType);
    }

    @SneakyThrows
    public static List<Map<String, Object>> toMapList(String jsonStr) {
        return OBJECT_MAPPER.readValue(jsonStr, new TypeReference<List<Map<String, Object>>>() {});
    }

    @SneakyThrows
    public static Map<String, String> toMap(String jsonStr) {
        return OBJECT_MAPPER.readValue(jsonStr, new TypeReference<Map<String, String>>() {});
    }

    @SneakyThrows
    public static JavaType toJavaType(Parameter parameter) {
        return OBJECT_MAPPER.getTypeFactory().constructType(parameter.getParameterizedType());
    }

    @SneakyThrows
    public static JavaType toJavaType(Type parameter) {
        return OBJECT_MAPPER.getTypeFactory().constructType(parameter);
    }
}
