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
package com.clougence.clouddm.console.web.service.upload;

import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.console.web.model.vo.datasource.ConsoleUploadVO;

public interface UploadService4Certificate {

    ConsoleUploadVO uploadCertificate(String uid, MultipartFile file);

    /**
     * Returns the trusted X.509 certificates in a PKCS#12 truststore as PEM.
     * The caller owns and clears the password array after use.
     */
    String parsePkcs12TrustStore(MultipartFile file, char[] trustStorePassword);

    String readCertificateData(String uid, String value);

    void deleteCertificateData(String uid, String value);
}
