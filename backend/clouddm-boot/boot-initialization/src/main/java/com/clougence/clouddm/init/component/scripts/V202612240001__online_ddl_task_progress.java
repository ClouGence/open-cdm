package com.clougence.clouddm.init.component.scripts;

import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.init.component.flyway.AbstractUpgradeJavaMigration;

public class V202612240001__online_ddl_task_progress extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        List<String> scripts = new ArrayList<>();
        scripts.add("ALTER TABLE dm_exec_auto_task ADD COLUMN progress_info VARCHAR(1024) NULL");
        return scripts;
    }
}
