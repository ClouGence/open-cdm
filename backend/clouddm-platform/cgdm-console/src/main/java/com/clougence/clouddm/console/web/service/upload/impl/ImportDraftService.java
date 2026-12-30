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
package com.clougence.clouddm.console.web.service.upload.impl;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.component.dataimport.convert.ImportValues;
import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.metadata.ImportTarget;
import com.clougence.clouddm.component.dataimport.model.ImportOptionsMO;
import com.clougence.clouddm.component.dataimport.model.ImportReportMO;
import com.clougence.clouddm.component.dataimport.reader.ImportFormat;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;
import com.clougence.clouddm.component.dataimport.reader.xlsx.XlsxUploadValidator;
import com.clougence.clouddm.component.dataimport.sql.ImportSqlBuilder;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.file.ConsoleFileStore;
import com.clougence.clouddm.console.web.component.file.LocalFileService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.service.upload.model.ImportDraftVO;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;
import com.clougence.schema.dialect.Dialect;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.function.EFunction;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class ImportDraftService extends AbstractUploadService {
    @Resource
    private LocalFileService  localFileService;

    @Resource
    private UserConfigService userConfigService;

    @Resource
    private ConsoleConfig     consoleConfig;

    private ImportReader reader() {
        int recordLimit = Math.toIntExact(userConfigService.sqlFileMaxSize() * MEGABYTE);
        return new ImportReader(recordLimit);
    }

    public ImportDraftVO upload(String uid, MultipartFile file, ImportOptionsMO options) {
        if (file == null || file.isEmpty() || file.getOriginalFilename() == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        String name = extractFileName(file.getOriginalFilename());
        String suffix = validate(name, options);
        int limit = userConfigService.sqlFileMaxSize();
        Supplier<ErrorMessageException> limitExceeded = () -> new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_LIMIT.name(), limit));
        checkFileSize(file.getSize(), limit * MEGABYTE, limitExceeded);
        Path staging = null;
        try {
            staging = createStagingFile(suffix);
            copyWithLimit(file.getInputStream(), staging, limit * MEGABYTE, limitExceeded);
            ImportReportMO report = readReport(staging, path -> inspectUpload(path, options));
            DmSysAttachmentDO attachment = localFileService.addAsEditing(uid, staging, name, SysAttachmentType.IMPORT_FILE);
            staging = null;
            return draft(attachment, options, report);
        } catch (IOException e) {
            log.error("Saving import draft failed.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_SAVE.name()));
        } finally {
            deleteQuietly(staging);
        }
    }

    public ImportDraftVO inspectDraft(String uid, long id, ImportOptionsMO options) {
        ImportDraftVO draft = localFileService.consumeEditing(uid, id, SysAttachmentType.IMPORT_FILE, (attachment, path) -> {
            validateDraft(attachment, path, options);
            ImportReportMO report = readReport(path, file -> reader().scan(file, options, null));
            return draft(attachment, options, report);
        });

        localFileService.renewEditing(uid, id);
        return draft;
    }

    private void validateDraft(DmSysAttachmentDO attachment, Path path, ImportOptionsMO options) throws IOException {
        validate(attachment.getFileName(), options);
        int limit = userConfigService.sqlFileMaxSize();
        checkFileSize(attachment.getFileSize(), limit * MEGABYTE, () -> new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_LIMIT.name(), limit)));
        if (Files.size(path) != attachment.getFileSize() || !ConsoleFileStore.sha256(path).equals(attachment.getFileHash())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }
    }

    public long convertToSql(String uid, long id, ImportOptionsMO options, List<String> levels, ImportTarget target, Dialect dialect, ValueHandler handler) {
        return localFileService.consumeEditing(uid, id, SysAttachmentType.IMPORT_FILE, (source, path) -> {
            validateDraft(source, path, options);
            String name = source.getFileName();
            String sqlName = name.substring(0, name.lastIndexOf('.')) + ".sql";
            Path staging = createStagingFile(".sql");
            try {
                try (BufferedWriter writer = Files.newBufferedWriter(staging, StandardCharsets.UTF_8)) {
                    ImportSqlBuilder sql = new ImportSqlBuilder(levels, target.getTable(), dialect, handler, writer, consoleConfig.getImportRowsPerStatement());
                    readReport(path, file -> ImportValues.convert(reader(), file, options, target, handler, sql));
                    writer.write(";\n");
                }
                return localFileService.addAsEditing(uid, staging, sqlName, SysAttachmentType.SQL_FILE).getId();
            } finally {
                deleteQuietly(staging);
            }
        });
    }

    private ImportDraftVO draft(DmSysAttachmentDO attachment, ImportOptionsMO options, ImportReportMO report) {
        return new ImportDraftVO(attachment.getId(), attachment.getFileHash(), options, report);
    }

    private String validate(String name, ImportOptionsMO options) {
        if (options == null || options.getFormat() == null || options.getFormat() == ImportFormat.SQL) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        if (name == null || name.length() > 255 || name.chars().anyMatch(Character::isISOControl)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        String suffix = "." + options.getFormat().name().toLowerCase(Locale.ROOT);
        if (name.length() <= suffix.length() || !name.toLowerCase(Locale.ROOT).endsWith(suffix)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }
        return suffix;
    }

    private ImportReportMO inspectUpload(Path path, ImportOptionsMO options) throws IOException {
        if (options.getFormat() == ImportFormat.XLSX) {
            XlsxUploadValidator.validate(path);
        }

        try {
            return reader().scan(path, options, null);
        } catch (DataImportException failure) {
            if (options.getFormat() != ImportFormat.XLSX || !options.getSheetHeaders().isEmpty()) {
                throw failure;
            }
            // Only the initial upload can fall back to sheet selection.
            return reader().listSheets(path);
        }
    }

    private ImportReportMO readReport(Path path, EFunction<Path, ImportReportMO, IOException> reader) {
        try {
            return reader.eApply(path);
        } catch (DataImportException e) {
            I18nDmMsgKeys reason = switch (e.getCode()) {
                case MAPPING -> I18nDmMsgKeys.TICKET_IMPORT_INVALID;
                case EMPTY -> I18nDmMsgKeys.TICKET_IMPORT_EMPTY;
                case CSV -> I18nDmMsgKeys.TICKET_IMPORT_CSV;
                case DUPLICATE_COLUMN -> I18nDmMsgKeys.TICKET_IMPORT_DUPLICATE_COLUMN;
                case FORMAT -> I18nDmMsgKeys.TICKET_IMPORT_FORMAT;
                case HEADER -> I18nDmMsgKeys.TICKET_IMPORT_HEADER;
                case JSON -> I18nDmMsgKeys.TICKET_IMPORT_JSON;
                case MISSING_KEY -> I18nDmMsgKeys.TICKET_IMPORT_MISSING_KEY;
                case NAME -> I18nDmMsgKeys.TICKET_IMPORT_NAME;
                case OPTIONS -> I18nDmMsgKeys.TICKET_IMPORT_OPTIONS;
                case SHEETS -> I18nDmMsgKeys.TICKET_IMPORT_SHEETS;
                case STOPPED -> I18nDmMsgKeys.TICKET_IMPORT_STOPPED;
                case TYPE -> I18nDmMsgKeys.TICKET_IMPORT_TYPE;
                case WIDTH -> I18nDmMsgKeys.TICKET_IMPORT_WIDTH;
                case WORKBOOK -> I18nDmMsgKeys.TICKET_IMPORT_WORKBOOK;
                case XLSX -> I18nDmMsgKeys.TICKET_IMPORT_XLSX;
            };

            String message = DmI18nUtils.getMessage(reason);
            if (e.getRow() > 0 || e.getColumn() > 0) {
                message = DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_PARSE, message, e.getRow(), e.getColumn());
            }

            throw new ErrorMessageException(message);
        } catch (CharacterCodingException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_UTF8));
        } catch (IOException e) {
            // Decoder and archive exceptions can contain raw file content.
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_READ.name()));
        }
    }
}
