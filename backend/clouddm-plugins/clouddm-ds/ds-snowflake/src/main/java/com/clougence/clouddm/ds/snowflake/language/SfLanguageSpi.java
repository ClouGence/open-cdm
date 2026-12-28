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
package com.clougence.clouddm.ds.snowflake.language;

import java.io.StringReader;
import java.util.Set;
import java.util.stream.Stream;

import com.clougence.clouddm.dsfamily.language.split.SplitStrategyCenter;
import com.clougence.clouddm.sdk.language.AbstractRequest;
import com.clougence.clouddm.sdk.language.DsLanguageSpi;
import com.clougence.clouddm.sdk.language.DsLanguageSupport;
import com.clougence.clouddm.sdk.language.LanguageResult;
import com.clougence.clouddm.sdk.language.completion.CompletionRequest;
import com.clougence.clouddm.sdk.language.completion.CompletionResult;
import com.clougence.clouddm.sdk.language.split.SplitRequest;
import com.clougence.clouddm.sdk.language.split.SplitResult;
import com.clougence.clouddm.sdk.language.validate.Diagnostic;
import com.clougence.clouddm.sdk.language.validate.DiagnosticSeverity;
import com.clougence.clouddm.sdk.language.validate.ValidateRequest;
import com.clougence.clouddm.sdk.language.validate.ValidateResult;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.dslpaser.ast.location.BlockLocation;
import com.clougence.dslpaser.ast.location.CodeLocation;
import com.clougence.sql.snowflake.parser.SfSplitAnalysisSpi;
import com.clougence.utils.StringUtils;

public class SfLanguageSpi implements DsLanguageSpi {

    private final MetaService                metaService;
    private final SfCompletionStrategyCenter completion = new SfCompletionStrategyCenter();
    private final SplitStrategyCenter        split      = new SplitStrategyCenter();

    public SfLanguageSpi(MetaService metaService){
        this.metaService = metaService;
    }

    @Override
    public Set<DsLanguageSupport> supports() {
        return Set.of(DsLanguageSupport.COMPLETE, DsLanguageSupport.VALIDATE, DsLanguageSupport.SPLIT);
    }

    @Override
    public CompletionResult complete(CompletionRequest request) {
        CompletionResult result = initResult(request, new CompletionResult());
        result.getItems().addAll(this.completion.complete(request, this.metaService));
        return result;
    }

    @Override
    public ValidateResult validate(ValidateRequest request) {
        ValidateResult result = initResult(request, new ValidateResult());
        if (request == null || StringUtils.isBlank(request.getSqlText())) {
            return result;
        }

        try (StringReader reader = new StringReader(request.getSqlText()); Stream<SplitScript> scripts = new SfSplitAnalysisSpi().splitScriptStream(reader, null, 1, 0)) {
            scripts.count();
            return result;
        } catch (AntlerSyntaxException e) {
            String[] lines = request.getSqlText().split("\\n", -1);
            int line = Math.max(1, Math.min(e.getLine(), lines.length));
            String lineText = lines[line - 1];
            int safeCodePoints = Math.max(0, Math.min(e.getColumn(), lineText.codePointCount(0, lineText.length())));
            int column = lineText.offsetByCodePoints(0, safeCodePoints);

            BlockLocation range = new BlockLocation();
            range.setStartPosition(new CodeLocation(line, column));
            range.setEndPosition(new CodeLocation(line, column + 1));

            Diagnostic diagnostic = new Diagnostic();
            diagnostic.setSeverity(DiagnosticSeverity.ERROR);
            diagnostic.setMessage(e.getMessage());
            diagnostic.setRange(range);
            result.getDiagnostics().add(diagnostic);
            return result;
        }
    }

    @Override
    public SplitResult split(SplitRequest request) {
        return this.split.split(request);
    }

    private static <T extends LanguageResult> T initResult(AbstractRequest request, T result) {
        if (request != null) {
            result.setRequestId(request.getRequestId());
            result.setRequestVersion(request.getRequestVersion());
        }
        return result;
    }
}
