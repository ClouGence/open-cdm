package com.clougence.clouddm.console.web.component.dsconfig.impl;

import com.clougence.clouddm.console.web.model.vo.datasource.DriverDownloadProgressVO;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class DriverDownloadTaskState {

    private final Set<String>        waitingUids = ConcurrentHashMap.newKeySet();
    private DriverDownloadProgressVO terminalProgress;

    DriverDownloadTaskState(String ownerUid){
        this.waitingUids.add(ownerUid);
    }

    synchronized DriverDownloadProgressVO addWaitingUid(String uid) {
        if (this.terminalProgress != null) {
            return this.terminalProgress;
        }

        this.waitingUids.add(uid);
        return null;
    }

    synchronized Set<String> finish(DriverDownloadProgressVO terminalProgress) {
        this.terminalProgress = terminalProgress;
        return Set.copyOf(this.waitingUids);
    }
}
