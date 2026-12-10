"""云账号同步地域配置测试。"""

import pytest

from app.service import cloud_account_service


def test_clean_sync_regions_keeps_all_and_values():
    assert cloud_account_service._clean_sync_regions('all') == 'all'
    assert cloud_account_service._clean_sync_regions(
        ' cn-hangzhou ,,cn-shanghai ',
    ) == 'cn-hangzhou,cn-shanghai'


def test_sync_region_scope_defaults_to_default_region():
    account = {'default_region': 'cn-hangzhou', 'sync_regions': ''}
    assert cloud_account_service._sync_region_scope(account) == 'cn-hangzhou'
    account['sync_regions'] = 'all'
    assert cloud_account_service._sync_region_scope(account) == 'all'


def test_list_regions_only_reads_local_database(monkeypatch, sqlite_engine):
    monkeypatch.setattr(
        cloud_account_service.resource_repo, 'list_regions',
        lambda account_id: ['cn-shanghai', 'cn-hangzhou'],
    )
    monkeypatch.setattr(
        cloud_account_service.account_repo, 'get_account',
        lambda account_id: {'id': account_id},
    )
    monkeypatch.setattr(
        cloud_account_service, '_require_credential',
        lambda account_id: pytest.fail('region filter must not require cloud credential'),
    )

    data = cloud_account_service.list_regions(1)

    assert data == {
        'account_id': 1,
        'regions': ['cn-hangzhou', 'cn-shanghai'],
        'error': '',
    }


def test_sync_regions_filters_cloud_regions_and_keeps_default_region(monkeypatch):
    monkeypatch.setattr(
        cloud_account_service.rds, 'describe_region_infos',
        lambda client: ['cn-hangzhou', 'cn-shanghai', 'cn-qingdao'],
    )
    monkeypatch.setattr(
        cloud_account_service.redis, 'describe_regions',
        lambda client: ['cn-shenzhen'],
    )
    monkeypatch.setattr(
        cloud_account_service.client_factory, 'get_rds_client',
        lambda account_id, credential, region: object(),
    )
    monkeypatch.setattr(
        cloud_account_service.redis, 'RedisRpcClient',
        lambda account_id, credential: object(),
    )
    account = {'id': 1, 'default_region': 'cn-hangzhou'}

    data = cloud_account_service._list_sync_regions(
        account, {}, 'cn-shanghai',
    )

    assert data == {
        'account_id': 1,
        'regions': ['cn-hangzhou', 'cn-shanghai'],
        'error': '',
    }
