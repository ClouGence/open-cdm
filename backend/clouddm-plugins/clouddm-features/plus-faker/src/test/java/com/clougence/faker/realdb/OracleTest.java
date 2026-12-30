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

public class OracleTest {

    //    @Test
    //    public void workloadTest() throws Exception {
    //        // Global Configuration
    //        FakerConfig fakerConfig = new FakerConfig();
    //        fakerConfig.setDbType(DsType.Oracle);
    //        fakerConfig.setTransaction(true);
    ////        fakerConfig.setPolicy("extreme");
    //        fakerConfig.setMinBatchSizePerOps(5);
    //        fakerConfig.setMaxBatchSizePerOps(10);
    //        fakerConfig.setMinOpsCountPerTransaction(5);
    //        fakerConfig.setMaxOpsCountPerTransaction(15);
    //        fakerConfig.setDataLoaderFactory(new PrecociousDataLoaderFactory());
    //        fakerConfig.addIgnoreError("ORA-00001");
    //        fakerConfig.setOpsRatio("I#10;U#10");
    //        fakerConfig.setCustomTpcConf("oracle-varcharmax.tpc");
    //        //        fakerConfig.addIgnoreError("restarting");
    //        //        fakerConfig.addIgnoreError("deadlocked");
    //        //        fakerConfig.addIgnoreError("was deadlocked on lock");
    //        //        fakerConfig.setOpsRatio("D#30");
    //
    //        // Generator, Configure Table
    //        DruidDataSource dataDs = DsUtils.dsOracle();
    //        FakerFactory factory = new FakerFactory(dataDs, fakerConfig);
    //        FakerRepository generator = new FakerRepository(factory);
    //        // FakerTable table = generator.addTable("console", "dbo", "tb_sqlserver_types");
    //        // FakerTable table = generator.addTable("console", "dbo", "stock");
    ////        FakerTable table = generator.addTable(null, "SCOTT", "TB_ORACLE_TYPES");
    ////        FakerTable table = generator.addTable("ORCL", "JUNYU_ORCL", "WORKER_STATS");
    //        FakerTable table2 = generator.addTable("ORCL", "JUNYU_ORCL", "WORKER_STATS_DATE");
    ////        FakerTable table2 = generator.addTable("ORCL", "JUNYU_ORCL", "KBS_QUESTION");
    ////        FakerTable table3 = generator.addTable("ORCL", "JUNYU_ORCL", "MULTI_PK");
    //        FakerTable table = generator.addTable(null, "CANAL_TEST_CASE", "TB_ORACLE_TYPES");
    //        table.setInsertPolitic(SqlPolitic.FullCol);
    //        table.setUpdateSetPolitic(SqlPolitic.RandomCol);
    //        table.apply();
    //        table2.setInsertPolitic(SqlPolitic.FullCol);
    //        table2.setUpdateSetPolitic(SqlPolitic.RandomCol);
    //        table2.apply();
    ////        table3.setInsertPolitic(SqlPolitic.FullCol);
    ////        table3.setUpdateSetPolitic(SqlPolitic.RandomCol);
    ////        table3.apply();
    //
    ////        table2.setInsertPolitic(SqlPolitic.FullCol);
    ////        table2.setUpdateSetPolitic(SqlPolitic.RandomCol);
    ////        table2.apply();
    //
    //        // Generate Data
    //        FakerEngine engine = new FakerEngine(dataDs, generator);
    //        engine.start(8, 16);
    //
    //        // Monitor Information
    //        long t = DmTime.millis();
    //        while (!engine.isExitSignal()) {
    //            if ((t + 1000) < DmTime.millis()) {
    //                t = DmTime.millis();
    //                System.out.println(engine.getMonitor());
    //            }
    //
    //            if (engine.getMonitor().getSucceedInsert() > 200000) {
    //                System.out.println(engine.getMonitor());
    //                engine.shutdown();
    //            }
    //        }
    //    }
}
