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
package com.clougence.clouddm.console.web.controller.cluster;

import static com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel.HIGH;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.DM_WORKER_MANAGE;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.DM_WORKER_READ;

import java.util.List;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.rpc.ResWebData;
import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.console.web.constants.DmControllerUrlPrefix;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.model.fo.cluster.SetConsolePluginActiveVersionFO;
import com.clougence.clouddm.console.web.model.fo.cluster.ToggleConsolePluginFO;
import com.clougence.clouddm.console.web.model.vo.cluster.ConsolePluginOverviewVO;
import com.clougence.clouddm.console.web.model.vo.cluster.ConsolePluginVersionVO;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.plugin.ConsolePluginService;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.rdp.service.RdpOpAuditService;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping(value = DmControllerUrlPrefix.CONSOLE_PREFIX + "/consolePlugin")
public class ConsolePluginController {

    @Resource
    private ConsolePluginService consolePluginService;

    @Resource
    private RdpOpAuditService    opAuditService;

    @RequestAuth(DM_WORKER_READ)
    @RequestMapping(value = "/overview", method = RequestMethod.POST)
    public ResWebData<ConsolePluginOverviewVO> overview() {
        return ResWebDataUtils.buildSuccess(this.consolePluginService.getOverview());
    }

    @RequestAuth(level = HIGH, value = DM_WORKER_MANAGE)
    @RequestMapping(value = "/upload", method = RequestMethod.POST)
    public ResWebData<ConsolePluginVersionVO> upload(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        ConsolePluginVersionVO vo = this.consolePluginService.uploadPlugin(uid, file);
        this.opAuditService.logAndAddOperationAudit( //
                puid, //
                uid, //
                request.getRequestURI(), //
                request.getRemoteAddr(), //
                vo.getId(), //
                vo, //
                HIGH, //
                AuditType.UPLOAD_CONSOLE_PLUGIN, //
                ResourceType.CONSOLE, //
                vo.getFileName());
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(DM_WORKER_READ)
    @RequestMapping(value = "/listVersions", method = RequestMethod.POST)
    public ResWebData<List<ConsolePluginVersionVO>> listVersions(@RequestParam("pluginId") Long pluginId) {
        return ResWebDataUtils.buildSuccess(this.consolePluginService.listVersions(pluginId));
    }

    @RequestAuth(level = HIGH, value = DM_WORKER_MANAGE)
    @RequestMapping(value = "/setActiveVersion", method = RequestMethod.POST)
    public ResWebData<?> setActiveVersion(@RequestBody @Valid SetConsolePluginActiveVersionFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        this.consolePluginService.setActiveVersion(uid, fo);
        this.opAuditService.logAndAddOperationAudit( //
                puid, //
                uid, //
                request.getRequestURI(), //
                request.getRemoteAddr(), //
                fo.getPluginId(), //
                fo, //
                HIGH, //
                AuditType.SET_CONSOLE_PLUGIN_ACTIVE_VERSION, //
                ResourceType.CONSOLE, //
                String.valueOf(fo.getPluginId()));
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = DM_WORKER_MANAGE)
    @RequestMapping(value = "/updateEnabled", method = RequestMethod.POST)
    public ResWebData<?> updateEnabled(@RequestBody @Valid ToggleConsolePluginFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        this.consolePluginService.updatePluginEnabled(uid, fo.getPluginId(), fo.getEnabled());
        AuditType auditType = Boolean.TRUE.equals(fo.getEnabled()) ? AuditType.ENABLE_CONSOLE_PLUGIN : AuditType.DISABLE_CONSOLE_PLUGIN;
        this.opAuditService.logAndAddOperationAudit( //
                puid, //
                uid, //
                request.getRequestURI(), //
                request.getRemoteAddr(), //
                fo.getPluginId(), //
                fo, //
                HIGH, //
                auditType, //
                ResourceType.CONSOLE, //
                String.valueOf(fo.getPluginId()));
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = DM_WORKER_MANAGE)
    @RequestMapping(value = "/delete", method = RequestMethod.POST)
    public ResWebData<?> delete(@RequestParam("pluginId") Long pluginId, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        this.consolePluginService.deletePlugin(uid, pluginId);
        this.opAuditService.logAndAddOperationAudit( //
                puid, //
                uid, //
                request.getRequestURI(), //
                request.getRemoteAddr(), //
                pluginId, //
                null, //
                HIGH, //
                AuditType.DELETE_CONSOLE_PLUGIN, //
                ResourceType.CONSOLE, //
                String.valueOf(pluginId));
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = DM_WORKER_MANAGE)
    @RequestMapping(value = "/restartNode", method = RequestMethod.POST)
    public ResWebData<?> restartNode(@RequestParam("consoleInstanceId") String consoleInstanceId, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        this.opAuditService.logAndAddOperationAudit( //
                puid, //
                uid, //
                request.getRequestURI(), //
                request.getRemoteAddr(), //
                consoleInstanceId, //
                null, //
                HIGH, //
                AuditType.RESTART_CONSOLE_NODE, //
                ResourceType.CONSOLE, //
                consoleInstanceId);
        this.consolePluginService.restartConsoleNode(uid, consoleInstanceId);
        return ResWebDataUtils.buildSuccess();
    }
}
