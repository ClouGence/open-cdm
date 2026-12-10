"""实例列表「注册到 CloudDM」的 prefill/test/submit 用例。

覆盖 happy-path 与关键分支：回写 ops_resource.cdm_ds_id、按 host 复用已有
数据源、不存在/缺连接地址的 404。console 侧调用（connect_ds/add_ds）按
test_register_ds 的既有模式打桩。
"""

import pytest
from sqlalchemy import text

from app.util.errors import ApiError


@pytest.fixture()
def instance_register_env(sqlite_engine, monkeypatch):
    """一条 MySQL 实例快照 + console 调用捕获。

    conftest 已把 instance_service / resource_repository 的 get_engine 指到
    内存 sqlite（ops_resource 表已建）；账号查询直接 mock 返回，避免再建表。
    """
    with sqlite_engine.begin() as conn:
        conn.execute(text("INSERT INTO ops_cloud_account (id, cloud_account_id, name) VALUES (1, '123', 'test')"))
        conn.execute(text('''
            INSERT INTO ops_resource
                (resource_type, account_id, region, cloud_id, connection_string,
                 engine, instance_name, level)
            VALUES
                ('RDS_INSTANCE', 1, 'cn-beijing', 'rm-test-1', 'rm-test-1.mysql.rds.aliyuncs.com',
                 'MySQL', 'infra-dbtest', 'S2')
        '''))

    calls = {'connect': [], 'add': []}

    def fake_connect(session_token, body):
        calls['connect'].append({'session': session_token, 'body': body})

    def fake_add(session_token, body):
        calls['add'].append({'session': session_token, 'body': body})
        return 5678

    from app.service import instance_service
    monkeypatch.setattr(instance_service.console_client, 'connect_ds', fake_connect)
    monkeypatch.setattr(instance_service.console_client, 'add_ds', fake_add)
    monkeypatch.setattr(instance_service, '_current_session_token', lambda: 'fake-session')
    monkeypatch.setattr(
        instance_service.account_repo, 'get_account',
        lambda account_id: {'id': account_id, 'name': 'test', 'cloud_account_id': '123'},
    )
    return {'calls': calls}


def _register_body(**extra):
    body = {
        'host': 'rm-test-1.mysql.rds.aliyuncs.com',
        'port': '3306',
        'engine': 'MySQL',
        'username': 'admin',
        'password': 'secret',
        'instance_desc': '',
    }
    body.update(extra)
    return body


def test_instance_register_submit_writes_back(instance_register_env, sqlite_engine):
    """提交：connectDs → addDs → dsId 回写 ops_resource.cdm_ds_id。"""
    from app.service import instance_service

    result = instance_service.register_ds_submit(1, 'cn-beijing', 'rm-test-1', 'RDS_INSTANCE', _register_body())

    assert result['ds_id'] == 5678
    assert result['reused'] is False
    assert result['instance_id'] == 'rm-test-1'
    assert result['account_id'] == 1
    assert result['region'] == 'cn-beijing'
    assert len(instance_register_env['calls']['connect']) == 1
    assert len(instance_register_env['calls']['add']) == 1
    add_body = instance_register_env['calls']['add'][0]['body']
    # 实例注册默认描述：地区/等级/实例名（level 缺省回落 S1 的分支由 prefill 用例覆盖）。
    assert add_body['instanceDesc'] == 'cn-beijing/S2/infra-dbtest'

    with sqlite_engine.connect() as conn:
        row = conn.execute(text(
            'SELECT cdm_ds_id, cdm_ds_synced_at FROM ops_resource WHERE cloud_id = \'rm-test-1\''
        )).mappings().first()
    assert row['cdm_ds_id'] == 5678
    assert row['cdm_ds_synced_at'] is not None


def test_instance_register_submit_reuses_existing_ds(instance_register_env, sqlite_engine):
    """同 host 已有存活数据源：不调 addDs，复用 dsId 并回写。"""
    from app.service import instance_service
    monkeypatch = pytest.MonkeyPatch()
    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'find_alive_ds_by_host',
        lambda host, port: {'id': 99, 'host': host},
    )
    try:
        result = instance_service.register_ds_submit(
            1, 'cn-beijing', 'rm-test-1', 'RDS_INSTANCE', _register_body()
        )
    finally:
        monkeypatch.undo()

    assert result['ds_id'] == 99
    assert result['reused'] is True
    assert len(instance_register_env['calls']['add']) == 0
    with sqlite_engine.connect() as conn:
        row = conn.execute(text('SELECT cdm_ds_id FROM ops_resource WHERE cloud_id = \'rm-test-1\'')).scalar()
    assert row == 99


def test_instance_register_test_no_write(instance_register_env):
    """测试连接：connectDs 真实建连但不落库。"""
    from app.service import instance_service

    result = instance_service.register_ds_test(1, 'cn-beijing', 'rm-test-1', 'RDS_INSTANCE', _register_body())

    assert result == {'tested': True}
    assert len(instance_register_env['calls']['connect']) == 1
    assert len(instance_register_env['calls']['add']) == 0


def test_instance_register_prefill(instance_register_env, monkeypatch):
    """预填：来自 ops_resource 快照 + 配置默认账号密码 + 集群/环境选项。"""
    from app.service import ds_register_service, instance_service
    monkeypatch.setattr(ds_register_service, 'default_credentials', lambda engine: ('ops', 'ops-pass'))
    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'list_clusters',
        lambda: [{'id': 3, 'cluster_desc': 'Main'}],
    )
    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'list_envs',
        lambda: [{'id': 7, 'env_name': 'prod'}],
    )
    # env_id 默认回落 dmops 配置（DMOPS_CDM_ENV_ID），测试固定为 7。
    monkeypatch.setattr(instance_service.config.Cdm, 'env_id', 7)

    data = instance_service.register_ds_prefill(1, 'cn-beijing', 'rm-test-1', 'RDS_INSTANCE')

    assert data['host'] == 'rm-test-1.mysql.rds.aliyuncs.com'
    assert data['port'] == '3306'
    assert data['ds_type'] == 'MySQL'
    assert data['instance_desc'] == 'cn-beijing/S2/infra-dbtest'
    assert data['username'] == 'ops'
    assert data['password'] == 'ops-pass'
    assert data['cluster_id'] == 3
    assert data['env_id'] == 7


def test_redis_instance_register_prefill_and_submit(instance_register_env, sqlite_engine, monkeypatch):
    """Redis 注册：默认凭证/实例端口/驱动映射，并复用通用 connectDs+addDs 流程。"""
    from app.service import instance_service

    monkeypatch.setattr(instance_service.ds_register, 'default_credentials', lambda engine: ('', ''))

    with sqlite_engine.begin() as conn:
        conn.execute(text('''
            INSERT INTO ops_resource
                (resource_type, account_id, region, cloud_id, connection_string,
                 engine, instance_name, level, port)
            VALUES
                ('REDIS_INSTANCE', 1, 'cn-beijing', 'r-test-1', 'r-test-1.redis.rds.aliyuncs.com',
                 'Redis', 'cache-test', 'S2', '6380')
        '''))

    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'find_alive_ds_by_host', lambda host, port: None,
    )
    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'list_clusters',
        lambda: [{'id': 3, 'cluster_desc': 'Main'}],
    )
    monkeypatch.setattr(
        instance_service.cdm_meta_repo, 'list_envs',
        lambda: [{'id': 7, 'env_name': 'prod'}],
    )
    monkeypatch.setattr(instance_service.config.Cdm, 'env_id', 7)
    monkeypatch.setattr(instance_service, '_current_session_token', lambda: 'fake-session')

    prefill = instance_service.register_ds_prefill(1, 'cn-beijing', 'r-test-1', 'REDIS_INSTANCE')
    submit_body = {
        'host': prefill['host'],
        'port': prefill['port'],
        'engine': 'Redis',
        'username': 'cache-user',
        'password': 'cache-pass',
        'instance_desc': '',
        'cluster_id': 3,
        'env_id': 7,
        'driver_family': prefill['driver_family'],
        'driver_version': prefill['driver_version'],
    }
    result = instance_service.register_ds_submit(1, 'cn-beijing', 'r-test-1', 'REDIS_INSTANCE', submit_body)

    assert prefill['port'] == '6380'
    assert prefill['ds_type'] == 'Redis'
    assert prefill['driver_family'] == 'Jedis'
    assert prefill['driver_version'] == '7.4.1'
    assert prefill['username'] == ''
    assert prefill['password'] == ''
    assert result['ds_id'] == 5678
    connect_body = instance_register_env['calls']['connect'][0]['body']
    add_body = instance_register_env['calls']['add'][0]['body']
    assert connect_body['configMap']['userName'] == 'cache-user'
    assert add_body['configMap']['userName'] == 'cache-user'
    assert connect_body['dsType'] == 'Redis'
    assert connect_body['configMap']['address'] == 'r-test-1.redis.rds.aliyuncs.com'
    assert connect_body['configMap']['port'] == '6380'
    assert connect_body['configMap']['driverFamily'] == 'Jedis'
    assert connect_body['configMap']['driverVersion'] == '7.4.1'
    assert add_body['instanceDesc'] == 'cn-beijing/S2/cache-test'


def test_instance_register_missing_resource_404(sqlite_engine, monkeypatch):
    """实例快照不存在：404，不触达 console。"""
    from app.service import instance_service
    monkeypatch.setattr(
        instance_service.account_repo, 'get_account',
        lambda account_id: {'id': account_id, 'name': 'test', 'cloud_account_id': '123'},
    )
    # get_resource JOIN ops_cloud_account，账号表至少有一行才能区分“账号存在”与“资源不存在”。
    with sqlite_engine.begin() as conn:
        conn.execute(text("INSERT INTO ops_cloud_account (id, cloud_account_id, name) VALUES (1, '123', 'test')"))

    with pytest.raises(ApiError) as exc:
        instance_service.register_ds_prefill(1, 'cn-beijing', 'rm-not-exist', 'RDS_INSTANCE')
    assert exc.value.http_status == 404
