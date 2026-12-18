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
package com.clougence.clouddm.sdk.execute.session.result;

import java.io.InterruptedIOException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import com.clougence.utils.format.WellKnowFormat;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ReaderOptions {

    private long                        columnBytesLimit;
    private long                        elementBytesLimit;
    private transient Predicate<String> elementValidator;
    private transient BooleanSupplier   cancellation;
    private String                      tempPath;
    private WellKnowFormat              dataFormat;
    private WellKnowFormat              timeFormat;
    private WellKnowFormat              dataTimeFormat;
    private WellKnowFormat              timeWithZoneFormat;
    private WellKnowFormat              dataTimeWithZoneFormat;

    public void checkCanceled() throws InterruptedIOException {
        if (cancellation != null && cancellation.getAsBoolean()) {
            throw new InterruptedIOException("Query canceled");
        }
    }

    public boolean acceptsElement(String value, boolean truncated, long columnBytes) {
        if (elementValidator == null) {
            return true;
        }

        return !truncated && columnBytes <= columnBytesLimit && (value == null || elementValidator.test(value));
    }
}
