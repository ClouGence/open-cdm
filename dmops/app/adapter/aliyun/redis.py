"""阿里云 Tair（兼容 Redis）RPC OpenAPI 调用封装。

产品 SDK 未发布到当前依赖源，这里按 RPC 协议直接调用公共网关，
并复用现有阿里云凭据客户端。
"""

import base64
import hashlib
import hmac
import json
import urllib.error
import urllib.parse
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from typing import Any

from app import config
from app.adapter.aliyun import credentials
from app.util.errors import ApiError

_VERSION = '2015-01-01'


class RedisRpcClient:
    """按账号凭据调用的 Redis RPC 客户端，实例本身只持有凭据配置。"""

    def __init__(self, account_id: int, credential: dict):
        self.account_id = account_id
        self.credential_client = credentials.get_credential_client(account_id, credential)

    def call(self, action: str, query: dict | None = None) -> dict:
        credential = self.credential_client.get_credential()
        params = {
            'Action': action,
            'Version': _VERSION,
            'Format': 'JSON',
            'AccessKeyId': credential.get_access_key_id(),
            'SignatureMethod': 'HMAC-SHA1',
            'SignatureVersion': '1.0',
            'SignatureNonce': uuid.uuid4().hex,
            'Timestamp': _utc_now(),
            **(query or {}),
        }
        if credential.get_security_token():
            params['SecurityToken'] = credential.get_security_token()
        params['Signature'] = _signature(params, credential.get_access_key_secret() + '&')

        url = 'https://r-kvstore.aliyuncs.com/?' + urllib.parse.urlencode(params)
        request = urllib.request.Request(url, method='GET')
        try:
            with urllib.request.urlopen(
                request,
                timeout=(config.Aliyun.connect_timeout_ms + config.Aliyun.read_timeout_ms) / 1000,
            ) as response:
                return json.loads(response.read().decode('utf-8'))
        except urllib.error.HTTPError as error:
            payload = error.read()
            try:
                detail = json.loads(payload.decode('utf-8'))
                code = detail.get('Code') or detail.get('code') or ''
                message = detail.get('Message') or detail.get('message') or str(error)
            except Exception:  # noqa: BLE001 - 保留原始网络异常即可
                code = str(error.code)
                message = str(error)
            raise ApiError(-500, '调用阿里云接口失败', f'{action} {code}: {message}', 500) from error
        except Exception:
            raise


def _utc_now() -> str:
    return datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')


def _percent_encode(value: str) -> str:
    return urllib.parse.quote(str(value), safe='').replace('+', '%20').replace('*', '%2A').replace('%7E', '~')


def _signature(params: dict, secret: str) -> str:
    canonical = '&'.join(
        f'{_percent_encode(key)}={_percent_encode(params[key])}' for key in sorted(params)
    )
    string_to_sign = 'GET&%2F&' + _percent_encode(canonical)
    digest = hmac.new(secret.encode('utf-8'), string_to_sign.encode('utf-8'), hashlib.sha1).digest()
    return base64.b64encode(digest).decode('utf-8')


def describe_regions(client: RedisRpcClient) -> list[str]:
    body = client.call('DescribeRegions')
    container = body.get('RegionIds') or {}
    return [
        item.get('RegionId', '').strip()
        for item in container.get('KVStoreRegion') or []
        if item.get('RegionId', '').strip()
    ]


def describe_all_instances(client: RedisRpcClient, region: str, max_items: int) -> tuple[list[dict[str, Any]], bool]:
    items: list[dict[str, Any]] = []
    page_number = 1

    while True:
        body = client.call('DescribeInstances', {
            'RegionId': region,
            'PageNumber': page_number,
            'PageSize': 50,
        })
        page_items = (body.get('Instances') or {}).get('KVStoreInstance') or []
        items.extend(page_items)

        total = int(body.get('TotalCount') or 0)
        if len(items) >= total or len(page_items) < 50:
            return items, False

        if len(items) >= max_items:
            return items[:max_items], True
        page_number += 1


def describe_memory_usages(client: RedisRpcClient, region: str,
                           instance_ids: list[str]) -> dict[str, dict[str, int]]:
    usages: dict[str, dict[str, int]] = {}
    for instance_id in instance_ids:
        end_time = datetime.now(timezone.utc)
        start_time = end_time - timedelta(minutes=5)
        try:
            body = client.call('DescribeHistoryMonitorValues', {
                'RegionId': region,
                'InstanceId': instance_id,
                'StartTime': start_time.strftime('%Y-%m-%dT%H:%M:%SZ'),
                'EndTime': end_time.strftime('%Y-%m-%dT%H:%M:%SZ'),
                'IntervalForHistory': '01m',
            })
            history = json.loads(body.get('MonitorHistory') or '{}')
        except Exception:
            # 内存水位是附加监控数据，失败时保留上一次同步的结果。
            continue
        for values in history.values():
            used_memory = _monitor_int(values, 'UsedMemory')
            quota_memory = _monitor_int(values, 'quotaMemory')
            if used_memory is not None and quota_memory:
                usages[instance_id] = {
                    'used_bytes': used_memory,
                    'quota_bytes': quota_memory,
                }
                break
    return usages



def _monitor_int(values: dict, key: str) -> int | None:
    try:
        return int(float(values.get(key)))
    except (TypeError, ValueError):
        return None

def describe_instance_tags(client: RedisRpcClient, region: str,
                           instance_ids: list[str]) -> dict[str, dict[str, str]]:
    tags_by_instance: dict[str, dict[str, str]] = {}
    for batch_start in range(0, len(instance_ids), 50):
        _describe_instance_tag_batch(
            client, region, instance_ids[batch_start:batch_start + 50], tags_by_instance,
        )
    return tags_by_instance


def _describe_instance_tag_batch(client: RedisRpcClient, region: str, instance_ids: list[str],
                                 tags_by_instance: dict[str, dict[str, str]]) -> None:
    next_token: str | None = None
    while True:
        query = {
            'RegionId': region,
            'ResourceType': 'INSTANCE',
        }
        for index, instance_id in enumerate(instance_ids, start=1):
            query[f'ResourceId.{index}'] = instance_id
        if next_token:
            query['NextToken'] = next_token
        body = client.call('ListTagResources', query)
        page_items = (body.get('TagResources') or {}).get('TagResource') or []
        for item in page_items:
            resource_id = item.get('ResourceId') or ''
            if not resource_id:
                continue
            tags_by_instance.setdefault(resource_id, {})[str(item.get('TagKey') or '').strip().lower()] = (
                item.get('TagValue') or ''
            )

        next_token = body.get('NextToken') or ''
        if not next_token:
            return tags_by_instance


def describe_memory_usages(client: RedisRpcClient, region: str,
                           instance_ids: list[str]) -> dict[str, dict[str, int]]:
    end_time = datetime.now(timezone.utc)
    start_time = end_time - timedelta(minutes=5)
    start_value = start_time.strftime('%Y-%m-%dT%H:%M:%SZ')
    end_value = end_time.strftime('%Y-%m-%dT%H:%M:%SZ')

    def query(instance_id: str) -> tuple[str, dict[str, int] | None]:
        try:
            body = client.call('DescribeHistoryMonitorValues', {
                'RegionId': region,
                'InstanceId': instance_id,
                'StartTime': start_value,
                'EndTime': end_value,
                'IntervalForHistory': '01m',
            })
            history = json.loads(body.get('MonitorHistory') or '{}')
        except Exception:
            # 内存水位是附加监控数据，失败时保留上一次同步结果。
            return instance_id, None

        for values in history.values():
            used_memory = _monitor_int(values, 'UsedMemory')
            quota_memory = _monitor_int(values, 'quotaMemory')
            if used_memory is not None and quota_memory:
                return instance_id, {
                    'used_bytes': used_memory,
                    'quota_bytes': quota_memory,
                }
        return instance_id, None

    usages: dict[str, dict[str, int]] = {}
    workers = max(1, min(8, len(instance_ids))) if instance_ids else 1
    with ThreadPoolExecutor(max_workers=workers) as pool:
        for instance_id, usage in pool.map(query, instance_ids):
            if usage is not None:
                usages[instance_id] = usage
    return usages


def _monitor_int(values: dict, key: str) -> int | None:
    try:
        return int(float(values.get(key)))
    except (TypeError, ValueError):
        return None
