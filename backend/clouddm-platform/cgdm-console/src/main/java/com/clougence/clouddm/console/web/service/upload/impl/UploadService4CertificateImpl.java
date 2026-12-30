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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.UnrecoverableKeyException;
import java.security.cert.X509Certificate;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.file.LocalFileService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.vo.datasource.ConsoleUploadVO;
import com.clougence.clouddm.console.web.service.upload.UploadService4Certificate;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;

@lombok.extern.slf4j.Slf4j
@Service
public class UploadService4CertificateImpl extends AbstractUploadService implements UploadService4Certificate {

    private static final long           TEXT_MAX_SIZE     = MEGABYTE;
    private static final long           BINARY_MAX_SIZE   = 10L * MEGABYTE;
    private static final String         UPLOAD_MARK       = "://upload:";
    private static final Set<String>    TEXT_FORMATS      = Set.of("pem", "key", "crt", "cer");
    private static final Set<String>    SUPPORTED_FORMATS = Set.of("pem", "key", "crt", "cer", "pk8", "p7b", "p12", "pfx", "jks");
    private static final Set<String>    PKCS12_FORMATS    = Set.of("p12", "pfx");
    private static final int            ASN1_SEQUENCE_TAG = 0x30;
    private static final Base64.Encoder PEM_ENCODER       = Base64.getMimeEncoder(64, new byte[] { '\n' });

    @Resource
    private LocalFileService            localFileService;

    @Override
    public ConsoleUploadVO uploadCertificate(String uid, MultipartFile file) {
        String fileName = this.normalizeFileName(file);
        String normalizedFormat = certificateFormat(fileName, SUPPORTED_FORMATS);
        long maxSize = TEXT_FORMATS.contains(normalizedFormat) ? TEXT_MAX_SIZE : BINARY_MAX_SIZE;
        this.checkFileSize(file.getSize(), maxSize, UploadService4CertificateImpl::fileTooLarge);

        Path staging = null;
        try {
            staging = this.createStagingFile(".cert");
            long fileSize = this.copyWithLimit(file.getInputStream(), staging, maxSize, UploadService4CertificateImpl::fileTooLarge);
            long attachmentId = this.localFileService.addAsEditing(uid, staging, fileName, SysAttachmentType.CERTIFICATE_FILE).getId();
            staging = null;

            ConsoleUploadVO vo = new ConsoleUploadVO();
            vo.setFileId(String.valueOf(attachmentId));
            vo.setFileName(fileName);
            vo.setFormat(normalizedFormat);
            vo.setSize(fileSize);
            return vo;
        } catch (ErrorMessageException e) {
            this.deleteQuietly(staging);
            throw e;
        } catch (Exception e) {
            this.deleteQuietly(staging);
            log.error(e.getMessage(), e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_SAVE_FAILED_ERROR.name(), e.getMessage()));
        }
    }

    @Override
    public String parsePkcs12TrustStore(MultipartFile file, char[] trustStorePassword) {
        String fileName = this.normalizeFileName(file);
        certificateFormat(fileName, PKCS12_FORMATS);
        this.checkFileSize(file.getSize(), BINARY_MAX_SIZE, UploadService4CertificateImpl::fileTooLarge);
        if (trustStorePassword == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_PASSWORD_REQUIRED_ERROR));
        }

        byte[] contents;
        try (InputStream input = file.getInputStream()) {
            contents = input.readNBytes((int) BINARY_MAX_SIZE + 1);
        } catch (IOException e) {
            log.error("Failed to read PKCS#12 truststore upload", e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_READ_FAILED_ERROR));
        }

        this.checkFileSize(contents.length, BINARY_MAX_SIZE, UploadService4CertificateImpl::fileTooLarge);
        // The JDK's PKCS12 provider can also load JKS. A PFX starts with an ASN.1 sequence.
        if (contents.length == 0 || contents[0] != ASN1_SEQUENCE_TAG) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_PARSE_FAILED_ERROR));
        }

        KeyStore trustStore = loadPkcs12(contents, trustStorePassword);
        return trustedCertificatesPem(trustStore);
    }

    @Override
    public String readCertificateData(String uid, String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (StringUtils.isBlank(value)) {
            return value;
        }
        if (value.startsWith("text://")) {
            if (StringUtils.isBlank(value.substring("text://".length()))) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_VALUE_INVALID_ERROR.name()));
            }
            return value;
        }
        if (!value.contains(UPLOAD_MARK)) {
            return value;
        }

        int index = value.indexOf(UPLOAD_MARK);
        String format = value.substring(0, index);
        String attachmentIdValue = value.substring(index + UPLOAD_MARK.length());
        if (StringUtils.isBlank(format) || StringUtils.isBlank(attachmentIdValue)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_VALUE_INVALID_ERROR.name()));
        }

        try {
            long attachmentId = Long.parseLong(attachmentIdValue);
            return this.localFileService.consumeEditing(uid, attachmentId, SysAttachmentType.CERTIFICATE_FILE, path -> {
                String storedFormat = fileFormat(path, format);
                String data = Base64.getEncoder().encodeToString(Files.readAllBytes(path));
                if (StringUtils.isBlank(data)) {
                    throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_RECORD_INVALID_ERROR.name()));
                }
                return storedFormat + "://" + data;
            });
        } catch (NumberFormatException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_VALUE_INVALID_ERROR.name()));
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_RESOLVE_FAILED_ERROR.name(), e.getMessage()));
        }
    }

    @Override
    public void deleteCertificateData(String uid, String value) {
        if (StringUtils.isBlank(value)) {
            return;
        }
        int index = value.indexOf(UPLOAD_MARK);
        if (index < 0) {
            return;
        }
        long attachmentId;
        try {
            attachmentId = Long.parseLong(value.substring(index + UPLOAD_MARK.length()));
        } catch (NumberFormatException e) {
            return;
        }

        try {
            this.localFileService.consumeEditing(uid, attachmentId, SysAttachmentType.CERTIFICATE_FILE, path -> null);
            this.localFileService.deleteRecord(attachmentId);
        } catch (Exception e) {
            log.warn("Delete temporary certificate failed, attachmentId: {}", attachmentId, e);
        }
    }

    private static String fileFormat(Path path, String expectedFormat) {
        String fileName = path.getFileName().toString();
        int index = fileName.lastIndexOf('.');
        String storedFormat = index < 0 ? "" : fileName.substring(index + 1).toLowerCase(Locale.ROOT);
        if (!SUPPORTED_FORMATS.contains(storedFormat) || !storedFormat.equalsIgnoreCase(expectedFormat)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_RECORD_INVALID_ERROR.name()));
        }
        return storedFormat;
    }

    private String normalizeFileName(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_EMPTY_ERROR.name()));
        }

        String originalFileName = file.getOriginalFilename();
        if (StringUtils.isBlank(originalFileName)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_FILE_NAME_EMPTY_ERROR.name()));
        }
        String fileName = this.extractFileName(originalFileName);
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_FILE_EXTENSION_EMPTY_ERROR.name()));
        }
        return fileName;
    }

    private static String certificateFormat(String fileName, Set<String> permittedFormats) {
        int index = fileName.lastIndexOf('.');
        String format = fileName.substring(index + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (!permittedFormats.contains(format)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_FORMAT_UNSUPPORTED_ERROR.name(), format));
        }

        return format;
    }

    private static KeyStore loadPkcs12(byte[] contents, char[] trustStorePassword) {
        char[] password = trustStorePassword.clone();
        try {
            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(new ByteArrayInputStream(contents), password);
            return trustStore;
        } catch (IOException | GeneralSecurityException e) {
            if (e.getCause() instanceof UnrecoverableKeyException) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_PASSWORD_INVALID_ERROR));
            }
            log.error("Failed to parse PKCS#12 truststore", e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_PARSE_FAILED_ERROR));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static String trustedCertificatesPem(KeyStore trustStore) {
        StringBuilder pem = new StringBuilder();
        try {
            Enumeration<String> aliases = trustStore.aliases();
            while (aliases.hasMoreElements()) {
                String alias = aliases.nextElement();
                if (trustStore.isKeyEntry(alias)) {
                    throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_KEY_ENTRY_ERROR));
                }
                if (trustStore.isCertificateEntry(alias) && trustStore.getCertificate(alias) instanceof X509Certificate certificate) {
                    pem.append("-----BEGIN CERTIFICATE-----\n").append(PEM_ENCODER.encodeToString(certificate.getEncoded())).append("\n-----END CERTIFICATE-----\n");
                }
            }
        } catch (GeneralSecurityException e) {
            log.error("Failed to extract trusted X.509 certificates from PKCS#12 truststore", e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_PARSE_FAILED_ERROR));
        }

        if (pem.isEmpty()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_PKCS12_TRUST_ENTRY_MISSING_ERROR));
        }

        return pem.toString();
    }

    private static ErrorMessageException fileTooLarge() {
        return new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_FILE_TOO_LARGE_ERROR.name()));
    }
}
