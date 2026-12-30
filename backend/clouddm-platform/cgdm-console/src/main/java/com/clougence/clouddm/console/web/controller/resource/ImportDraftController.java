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
package com.clougence.clouddm.console.web.controller.resource;

import static com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel.HIGH;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.rpc.ResWebData;
import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.component.dataimport.model.ImportOptionsMO;
import com.clougence.clouddm.console.web.constants.DmControllerUrlPrefix;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.upload.impl.ImportDraftService;
import com.clougence.clouddm.console.web.service.upload.model.ImportDraftVO;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping(value = DmControllerUrlPrefix.CONSOLE_PREFIX + "/resource/importFile")
public class ImportDraftController {
    @Resource
    private ImportDraftService importDraftService;

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/upload", method = RequestMethod.POST)
    public ResWebData<ImportDraftVO> upload(@RequestPart("file") MultipartFile file, @RequestPart("options") ImportOptionsMO options, HttpServletRequest request) {
        String uid = (String) request.getAttribute(RdpUserService.UID);
        return ResWebDataUtils.buildSuccess(this.importDraftService.upload(uid, file, options));
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/inspect", method = RequestMethod.POST)
    public ResWebData<ImportDraftVO> inspect(@RequestParam("attachmentId") long attachmentId, @RequestBody ImportOptionsMO options, HttpServletRequest request) {
        String uid = (String) request.getAttribute(RdpUserService.UID);
        return ResWebDataUtils.buildSuccess(this.importDraftService.inspectDraft(uid, attachmentId, options));
    }
}
