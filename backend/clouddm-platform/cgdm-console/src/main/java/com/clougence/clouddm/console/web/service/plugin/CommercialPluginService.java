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
package com.clougence.clouddm.console.web.service.plugin;

import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.console.web.model.fo.cluster.SetCommercialPluginActiveVersionFO;
import com.clougence.clouddm.console.web.model.vo.cluster.CommercialPluginOverviewVO;
import com.clougence.clouddm.console.web.model.vo.cluster.CommercialPluginVersionVO;

public interface CommercialPluginService {

    CommercialPluginOverviewVO getOverview(String puid);

    CommercialPluginVersionVO uploadPlugin(String uid, MultipartFile file);

    List<CommercialPluginVersionVO> listVersions(Long pluginId);

    void setActiveVersion(String uid, SetCommercialPluginActiveVersionFO fo);

    void updatePluginEnabled(String uid, Long pluginId, boolean enabled);

    void deletePlugin(String uid, Long pluginId);

    void restartWorker(Long workerId);

    void restartConsoleNode(String uid, String consoleInstanceId);
}
