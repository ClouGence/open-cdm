"""Redis 实例同步映射、入库与列表筛选测试。"""

import sqlalchemy
import json

from app.adapter.aliyun import redis
from app.infra import resource_repository as resource_repo
from app.service import cloud_account_service


def test_redis_resource_mapping():
    """Redis 字段映射与标签映射。"""
    instance = {
        'InstanceId': 'r-new',
        'Capacity': 2048,
        'InstanceName': 'redis-new',
        'InstanceType': 'Tair',
        'EngineVersion': '6.0',
        'InstanceClass': 'tair.rdb.1g',
        'EditionType': 'standard',
        'InstanceStatus': 'Normal',
        'ChargeType': 'PostPaid',
        'NetworkType': 'VPC',
        'ConnectionDomain': 'r-new.redis.rds.aliyuncs.com',
        'Port': 6379,
        'VpcId': 'vpc-1',
        'VSwitchId': 'vsw-1',
        'ZoneId': 'cn-hangzhou-a',
    }
    tags = {'r-new': {'owner': 'cong', 'level': 'S1', 'prodline': 'core'}}
    mapped = cloud_account_service._redis_resource_from_instance('cn-hangzhou', instance, tags)
    assert mapped == {
        'region': 'cn-hangzhou',
        'cloud_id': 'r-new',
        'instance_name': 'redis-new',
        'engine': 'Tair',
        'engine_version': '6.0',
        'instance_class': 'tair.rdb.1g',
        'instance_type': 'standard',
        'status': 'Normal',
        'pay_type': 'PostPaid',
        'network_type': 'VPC',
        'connection_string': 'r-new.redis.rds.aliyuncs.com',
        'port': 6379,
        'vpc_id': 'vpc-1',
        'vswitch_id': 'vsw-1',
        'zone_id': 'cn-hangzhou-a',
        'memory_mb': 2048,
        'create_time': None,
        'expire_time': None,
        'owner': 'cong',
        'level': 'S1',
        'prodline': 'core',
    }


def test_resource_type_constants():
    assert resource_repo.RDS_TYPE == 'RDS_INSTANCE'
    assert resource_repo.REDIS_TYPE == 'REDIS_INSTANCE'


def test_redis_memory_usage_takes_latest_valid_point():
    class Client:
        def call(self, action, query):
            assert action == 'DescribeHistoryMonitorValues'
            assert query['InstanceId'] == 'r-1'
            return {
                'MonitorHistory': json.dumps({
                    '2026-12-10T10:00:00Z': {'UsedMemory': '1024', 'quotaMemory': '4096'},
                }),
            }

    usage = redis.describe_memory_usages(Client(), 'cn-hangzhou', ['r-1'])
    assert usage == {'r-1': {'used_bytes': 1024, 'quota_bytes': 4096}}


def test_redis_rpc_signature_is_base64_hmac_sha1():
    params = {
        'Action': 'DescribeInstances',
        'Format': 'JSON',
        'RegionId': 'cn-hangzhou',
    }
    signature = redis._signature(params, 'secret&')
    assert len(signature) == 28
    assert signature.endswith('=')


def test_redis_describe_instances_stops_on_last_page():
    class Client:
        def __init__(self):
            self.pages = [
                {'Instances': {'KVStoreInstance': [{'InstanceId': f'r-{index}'} for index in range(50)]},
                 'TotalCount': 60},
                {'Instances': {'KVStoreInstance': [{'InstanceId': 'r-50'}]}, 'TotalCount': 60},
            ]
            self.page_number = 0

        def call(self, action, query):
            assert action == 'DescribeInstances'
            assert query['PageNumber'] == self.page_number + 1
            self.page_number += 1
            return self.pages[self.page_number - 1]

    instances, truncated = redis.describe_all_instances(Client(), 'cn-hangzhou', 5000)
    assert len(instances) == 51
    assert not truncated


def test_redis_instance_tags_query_uses_resource_ids():
    class Client:
        def call(self, action, query):
            assert action == 'ListTagResources'
            assert query['ResourceId.1'] == 'r-1'
            assert query['ResourceId.2'] == 'r-2'
            return {
                'TagResources': {'TagResource': [
                    {'ResourceId': 'r-1', 'TagKey': 'owner', 'TagValue': 'cong'},
                    {'ResourceId': 'r-2', 'TagKey': 'prodline', 'TagValue': 'core'},
                ]},
            }

    tags = redis.describe_instance_tags(Client(), 'cn-hangzhou', ['r-1', 'r-2'])
    assert tags == {
        'r-1': {'owner': 'cong'},
        'r-2': {'prodline': 'core'},
    }
