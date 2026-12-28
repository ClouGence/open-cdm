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
package com.clougence.faker.realdb;

public class DmTest {

    //    @Test
    //    public void workloadTest() throws Exception {
    //        // Global Configuration
    //        FakerConfig fakerConfig = new FakerConfig();
    //        fakerConfig.setDbType(DsType.Dameng);
    //        fakerConfig.setTransaction(false);
    //        //        fakerConfig.setPolicy("extreme");
    //        fakerConfig.setDataLoaderFactory(new PrecociousDataLoaderFactory());
    //        fakerConfig.addIgnoreError("Unique constraint");
    //        fakerConfig.addIgnoreError("Data truncation: Incorrect datetime value");
    //        fakerConfig.addIgnoreError("Data truncation: Out of range value for column");
    //        //fakerConfig.setOpsRatio("INSERT#30");
    //        fakerConfig.setWriteQps(10);
    //
    //        // Generator, Configure Table
    //        DruidDataSource dataDs = DsUtils.dsDm8();
    //        FakerFactory factory = new FakerFactory(dataDs, fakerConfig);
    //        FakerRepository generator = new FakerRepository(factory);
    //
    //        List<FakerTable> tables = new ArrayList<>();
    //        tables.add(generator.addTable(null, "TESTER", "TB_DM_TYPES_FOR_V8"));
    //        //        tables.add(generator.addTable("devtester", null, "1table"));
    //        //        tables.add(generator.addTable("devtester", null, "alert_config_detail"));
    //        //        tables.add(generator.addTable("devtester", null, "alert_event_log"));
    //        //        tables.add(generator.addTable("devtester", null, "alert_receiver"));
    //        //        tables.add(generator.addTable("mode_test", null, "td_ccwjq_2020"));
    //        //        tables.add(generator.addTable("devtester", null, "pk_table_time"));
    //        //        tables.add(generator.addTable("devtester", null, "column_default_datetime"));
    //        //        tables.add(generator.addTable("devtester", null, "test_bit"));
    //
    //        for (FakerTable tab : tables) {
    //            tab.setInsertPolitic(SqlPolitic.FullCol);
    //            tab.apply();
    //        }
    //
    //        // Generate Data
    //        FakerEngine engine = new FakerEngine(dataDs, generator);
    //        engine.start(3, 10);
    //
    //        // Monitor Information
    //        long t = DmTime.millis();
    //        while (!engine.isExitSignal()) {
    //            if ((t + 1000) < DmTime.millis()) {
    //                t = DmTime.millis();
    //                System.out.println(engine.getMonitor());
    //            }
    //
    //            if (engine.getMonitor().getSucceedInsert() > 1000000) {
    //                System.out.println(engine.getMonitor());
    //                engine.shutdown();
    //            }
    //        }
    //    }
}
