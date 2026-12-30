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
package com.clougence.clouddm.worker.component.autoexec;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.clougence.clouddm.api.console.rollback.*;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.clouddm.sdk.rollback.RollbackRequest;
import com.clougence.clouddm.sdk.rollback.RollbackResult;
import com.clougence.clouddm.worker.component.resource.TaskDsResourceManager;
import com.clougence.drivers.DsObject;

public class RollbackTransferTest {

    @Rule
    public final TemporaryFolder        tempDir  = new TemporaryFolder();

    private final WorkerIdentity        identity = new WorkerIdentity();

    private final RollbackCaptureDTO    task     = new RollbackCaptureDTO();

    private final List<String>          events   = new ArrayList<>();

    private final ByteArrayOutputStream uploaded = new ByteArrayOutputStream();

    private RollbackArtifactDTO         finished;

    private String                      uploadId;

    private RollbackCaptureWorker       worker;

    private Connection                  observer;

    private int                         openConnections;

    @Test
    public void runningJobIsExcludedBeforeClaim() {
        worker.poll(identity, plugin(new byte[0], new RollbackResult(0, 0)), List.of(task.getJobId()));
        Assert.assertTrue(events.isEmpty());
        Assert.assertNull(observer);
    }

    @Before
    public void setUp() {
        DataSourceConfig config = new DataSourceConfig();
        config.setDataSourceType(DataSourceType.MySQL);
        task.setJobId(42L);
        task.setAttachmentId(99L);
        task.setCaptureAttempt(2);
        task.setCheckpoint("checkpoint");
        task.setDsConfig(config);
        task.setRollbackPolicy(new RollbackPolicyConfig(3, 24));

        Class<DataRollbackRService> rpcType = DataRollbackRService.class;
        DataRollbackRService rpc = (DataRollbackRService) Proxy.newProxyInstance(rpcType.getClassLoader(), new Class<?>[] { rpcType }, (proxy, method, args) -> {
            Assert.assertSame(identity, args[0]);
            Assert.assertEquals(0, openConnections);
            switch (method.getName()) {
                case "pollCapture" -> {
                    List<?> running = (List<?>) args[1];
                    return running.contains(task.getJobId()) ? null : task;
                }
                case "uploadChunk" -> {
                    RollbackChunkDTO chunk = (RollbackChunkDTO) args[1];
                    Assert.assertEquals(task.getJobId(), chunk.getJobId());
                    Assert.assertEquals(uploaded.size(), chunk.getOffset().longValue());
                    if (uploadId == null) {
                        uploadId = chunk.getUploadId();
                    }

                    Assert.assertEquals(uploadId, chunk.getUploadId());
                    uploaded.write(chunk.getData());
                    events.add("upload");
                }
                case "finishArtifact" -> {
                    finished = (RollbackArtifactDTO) args[1];
                    Assert.assertEquals(task.getJobId(), finished.getJobId());
                    Assert.assertEquals(task.getAttachmentId(), finished.getAttachmentId());
                    Assert.assertEquals(uploadId, finished.getUploadId());
                    events.add("finish");
                }
                case "reportOutcome" -> {
                    RollbackOutcomeDTO outcome = (RollbackOutcomeDTO) args[1];
                    Assert.assertEquals(task.getJobId(), outcome.getJobId());
                    Assert.assertEquals(task.getAttachmentId(), outcome.getAttachmentId());
                    Assert.assertEquals(task.getCaptureAttempt(), outcome.getCaptureAttempt());
                    events.add(outcome.getStatus());
                }
                default -> throw new AssertionError(method.getName());
            }
            return null;
        });

        Class<TaskDsResourceManager> type = TaskDsResourceManager.class;
        TaskDsResourceManager resources = (TaskDsResourceManager) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            Assert.assertEquals("requestResource", method.getName());
            Assert.assertSame(config, args[0]);
            observer = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class }, (connection, operation, parameters) -> {
                Assert.assertEquals("close", operation.getName());
                openConnections--;
                return null;
            });

            openConnections++;
            return new DsObject<>(new Properties(), observer, null);
        });

        worker = new RollbackCaptureWorker(rpc, resources, tempDir.getRoot().toPath());
    }

    @Test
    public void uploadsPlainSqlWithSha256AndCountsBeforeCommitReport() throws Exception {
        byte[] content = "DELETE FROM t WHERE id=1;\n".repeat(90000).getBytes(StandardCharsets.UTF_8);
        worker.poll(identity, plugin(content, new RollbackResult(90000, 2)), List.of());

        Assert.assertEquals(List.of("upload", "upload", "upload", "finish", "COMMITTED"), events);
        Assert.assertArrayEquals(content, uploaded.toByteArray());
        Assert.assertEquals(content.length, finished.getFileSize().longValue());
        Assert.assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)), finished.getFileSha256());
        Assert.assertEquals(90000L, finished.getBackupRows().longValue());
        Assert.assertEquals(2, finished.getStatementCount().intValue());
        Assert.assertArrayEquals(new String[0], tempDir.getRoot().list());
    }

    @Test
    public void commitsEmptyCaptureWithoutUploading() {
        worker.poll(identity, plugin(new byte[0], new RollbackResult(0, 0)), List.of());
        Assert.assertEquals(List.of("COMMITTED"), events);
        Assert.assertArrayEquals(new String[0], tempDir.getRoot().list());
    }

    @Test
    public void discardsPartialOutputOnGenerationFailure() {
        worker.poll(identity, plugin(new byte[] { 1 }, null), List.of());
        Assert.assertEquals(List.of("CAPTURE_FAILED"), events);
        Assert.assertArrayEquals(new String[0], tempDir.getRoot().list());
    }

    @Test
    public void rejectsOversizedOrInconsistentOutputBeforeUpload() {
        worker.poll(identity, plugin(new byte[3 * 1024 * 1024 + 1], new RollbackResult(1, 1)), List.of());
        worker.poll(identity, plugin(new byte[0], new RollbackResult(1, 1)), List.of());
        worker.poll(identity, plugin(new byte[] { 1 }, new RollbackResult(0, 0)), List.of());
        Assert.assertEquals(List.of("CAPTURE_FAILED", "CAPTURE_FAILED", "CAPTURE_FAILED"), events);
        Assert.assertArrayEquals(new String[0], tempDir.getRoot().list());
    }

    private DataRollbackSpi plugin(byte[] content, RollbackResult result) {
        return new DataRollbackSpi() {
            @Override
            public boolean supports(DataSourceType type) {
                return type == DataSourceType.MySQL;
            }

            @Override
            public void precheck(DataSourceConfig config, Connection connection) {
                throw new AssertionError("Recovery must not execute backup prechecks.");
            }

            @Override
            public String getCheckpoint(Connection connection) {
                throw new AssertionError("Recovery must reuse the persisted checkpoint.");
            }

            @Override
            public RollbackResult generate(RollbackRequest request, Connection connection, OutputStream sql) throws Exception {
                Assert.assertSame(observer, connection);
                Assert.assertEquals(1, openConnections);
                Assert.assertEquals(task.getJobId().longValue(), request.jobId());
                Assert.assertEquals(task.getAttachmentId().longValue(), request.attemptId());
                Assert.assertSame(task.getDsConfig(), request.config());
                Assert.assertEquals(3L * 1024 * 1024, request.maxBytes());
                Assert.assertEquals(task.getCheckpoint(), request.checkpoint());
                Files.writeString(request.workDir().resolve("scratch"), "temporary data");
                sql.write(content);
                if (result == null) {
                    throw new IllegalStateException("Expired checkpoint.");
                }
                return result;
            }
        };
    }
}
