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
package com.clougence.clouddm.file.convert;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;

import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.sdk.execute.resultset.file.DmFileType;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvert;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvertReport;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultReader;
import com.clougence.clouddm.sdk.service.execute.SessionService;

public abstract class AbstractResultFileFormatConvert implements FileFormatConvert {

    private final SessionService service;

    protected AbstractResultFileFormatConvert(SessionService service){
        this.service = service;
    }

    @Override
    public long convertToStream(String exportId, DmFileType srcType, File srcFile, OutputStream output, FileFormatConvertReport report, String optionStr) throws IOException {
        if (srcType != DmFileType.ResultSet) {
            throw new IOException("Unsupported source file type: " + srcType);
        }

        try (ResultReader reader = service.getResultService().openReader(srcFile.getAbsoluteFile())) {
            ExportOption option = ExportOption.parse(optionStr, reader.getMetadataInfo());
            if (option.getColumns().stream().noneMatch(ExportColumn::isExport)) {
                return 0;
            }

            try (ResultExportRows rows = new ResultExportRows(service, reader, option, exportId, report)) {
                writeRows(output, rows, option);
                rows.verifyComplete();
                output.flush();
                long count = rows.getCount();
                report.reportProcess("Processing[" + exportId + "] " + count + " rows", 0, count, count);
                return count;
            }
        }
    }

    protected abstract void writeRows(OutputStream output, ResultExportRows rows, ExportOption option) throws IOException;
}
