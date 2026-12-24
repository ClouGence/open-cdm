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
package com.clougence.clouddm.sdk.sql.analysis.behavior;

import com.clougence.clouddm.sdk.Spi;
import com.clougence.clouddm.sdk.sql.analysis.security.ContextInfo;
import com.clougence.schema.umi.struts.UmiTypes;

import java.io.Reader;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Analyzes semantic behaviors and resource relationships expressed by SQL statements.
 *
 * <p>This SPI reports behavior facts only. It does not calculate permission plans, map behaviors to
 * CloudDM authorization labels, or check whether the current principal has permission.</p>
 */
public interface BehaviorAnalysisSpi extends Spi {

    /** The caller owns and closes {@code queryReader}. */
    Stream<StatementBehavior> analysisBehaviorStream(Reader queryReader, Map<UmiTypes, Object> levels, int baseLine, int baseColumn);

    /** Supplies runtime metadata context; existing implementations keep the original analysis contract. */
    default Stream<StatementBehavior> analysisBehaviorWithContextStream(Reader reader, ContextInfo context, int baseLine, int baseColumn) {
        return analysisBehaviorStream(reader, context.getLevelsParam(), baseLine, baseColumn);
    }

    /**
     * Analyzes a statement that {@code SplitAnalysisSpi} has already cut out of its script. The result is that of
     * {@link #analysisBehaviorWithContextStream}; an implementation overrides this to skip splitting the text again.
     */
    default Stream<StatementBehavior> analysisStatementWithContextStream(Reader reader, ContextInfo context, int baseLine, int baseColumn) {
        return analysisBehaviorWithContextStream(reader, context, baseLine, baseColumn);
    }
}
