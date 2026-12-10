"""注册数据源到 CloudDM 的共享逻辑。

实例列表（直接注册源实例）与备份演练（注册源端/克隆实例）共用同一套
引擎映射、默认凭证与 connectDs/addDs 请求组装，入口各自在
instance_service / backup_drill_service，本模块只放无业务上下文的公共部分。
"""

import json
import logging

from app import config
from app.adapter.clouddm import console_client
from app.infra import cdm_meta_repository as cdm_meta_repo
from app.infra import config_repository as config_repo
from app.util.convert import clean_str
from app.util.errors import ApiError
from app.util.web import response

logger = logging.getLogger(__name__)

# 引擎 → CloudDM 数据源类型映射（端口/驱动为预填默认值，端口优先实例快照）。
ENGINE_DS_TYPES = {
    'mysql': {
        'ds_type': 'MySQL',
        'port': '3306',
        'driver_family': 'MySQL Connector/J',
        'driver_version': '8.4.0',
    },
    'postgresql': {
        'ds_type': 'PostgreSQL',
        'port': '5432',
        'driver_family': 'PostgreSQL JDBC',
        'driver_version': '42.7.10',
    },
    'redis': {
        'ds_type': 'Redis',
        'port': '6379',
        'driver_family': 'Jedis',
        'driver_version': '7.4.1',
    },
}

# 配置管理里默认账号密码的键（JSON {user, passwd}）。
DEFAULT_RDS_CREDENTIAL_KEY = 'rds_default_u_p'
DEFAULT_REDIS_CREDENTIAL_KEY = 'redis_default_u_p'


def register_ds_supported(engine: str) -> bool:
    """引擎是否支持注册为 CloudDM 数据源，供列表预判（前端据此禁用按钮）。"""
    return engine.strip().lower() in ENGINE_DS_TYPES


def resolve_ds_type(engine: str) -> dict:
    """按引擎名取映射，未支持的引擎报业务错误。"""
    ds_type = ENGINE_DS_TYPES.get(clean_str(engine).lower())
    if ds_type is None:
        raise ApiError(
            response.CODE_BAD_REQUEST,
            f'暂不支持的引擎类型：{engine or "未知"}',
            f'unsupported engine: {engine!r}',
            400,
        )
    return ds_type


def default_credentials(engine: str) -> tuple[str, str]:
    """从配置管理读取指定引擎的默认账号密码。

    配置缺失返回空串（用户手填，非错误）；已配置但值不是合法 JSON（如加密存了但
    解密失败拿到密文）时显式报错——静默空白会让用户误以为没配置过。
    """
    ds_type = resolve_ds_type(engine)
    credential_key = DEFAULT_REDIS_CREDENTIAL_KEY if ds_type['ds_type'] == 'Redis' else DEFAULT_RDS_CREDENTIAL_KEY
    row = config_repo.get_by_key(credential_key)
    if row is None:
        return '', ''
    value = row.get('config_value') or ''
    if not value:
        return '', ''
    try:
        parsed = json.loads(value)
    except ValueError as error:
        raise ApiError(
            code=-500,
            user_message=f'配置项 {credential_key} 值不是合法 JSON（{{"user","passwd"}}），请在配置管理中修正',
            message=f'{credential_key} invalid json: {error}',
            http_status=500,
        ) from error
    return clean_str(parsed.get('user')), clean_str(parsed.get('passwd'))


def body_int(body: dict, name: str) -> int:
    value = body.get(name)
    try:
        return int(value) if value is not None else 0
    except (TypeError, ValueError) as error:
        raise ApiError(
            response.CODE_BAD_REQUEST,
            f'参数 {name} 必须是整数',
            f'invalid int field {name}={value!r}',
            400,
        ) from error


def build_ds_config_body(body: dict) -> dict:
    """connectDs / addDs 共用的 configMap + 顶层字段组装。

    密码等敏感字段仅存在于本次请求内存，不落库。
    集群/环境由弹窗选择传入（prefill 时下发了选项与默认值），为空回落配置默认。
    """
    host = clean_str(body.get('host'))
    port = clean_str(body.get('port'))
    username = clean_str(body.get('username'))
    password = clean_str(body.get('password'))
    driver_family = clean_str(body.get('driver_family'))
    driver_version = clean_str(body.get('driver_version'))
    if not host or not port or not username or not password:
        raise ApiError(
            response.CODE_BAD_REQUEST,
            '连接地址、端口、账号、密码均为必填',
            'missing ds fields for register',
            400,
        )

    ds_type = resolve_ds_type(clean_str(body.get('engine')))
    # 驱动项允许前端微调（预填默认值来自 drivers.xml），为空回落引擎默认。
    driver_family = driver_family or ds_type['driver_family']
    driver_version = driver_version or ds_type['driver_version']

    config_map = {
        'address': host,
        'port': port,
        'driverFamily': driver_family,
        'driverVersion': driver_version,
        'securityType': 'USER_PASSWD',
        # console 消费的键名是 Java 字段名 userName（Fields 为
        # @FieldNameConstants 常量），不是 username——写错会被静默忽略，
        # JDBC 用户名为空时回落 sidecar 进程的 OS 用户（曾表现为 'cong'@'x.x.x.x'）。
        'userName': username,
        'password': password,
    }
    cluster_id = body_int(body, 'cluster_id') or config.Cdm.cluster_id
    return {
        'dsType': ds_type['ds_type'],
        'clusterId': cluster_id,
        'configMap': config_map,
    }


def build_add_ds_body(instance_desc: str, ds_config_body: dict, env_id: int) -> dict:
    """addDs 请求体：dsId=null（新增）。"""
    return {
        'dsId': None,
        'dsType': ds_config_body['dsType'],
        'clusterId': ds_config_body['clusterId'],
        'envId': env_id,
        'instanceDesc': instance_desc,
        'configMap': ds_config_body['configMap'],
    }


def register_to_clouddm(session_token: str, resource: dict, body: dict) -> dict:
    """提交注册：再验证一次 connectDs，查重后 addDs 或复用已有数据源。

    提交前重测而非信任前端"已测试"状态——表单在测试后可能被改动。
    查重：按连接地址等值查 dm_ds（cdm_meta_repository 例外登记），已存在未删除的
    数据源直接复用其 dsId，不重复创建——实例本来就录入过 CloudDM 是常见形态。

    返回 {ds_id, reused}，调用方自行决定是否回写状态。
    """
    ds_body = build_ds_config_body(body)
    env_id = body_int(body, 'env_id') or config.Cdm.env_id
    level = clean_str(resource.get('level')) or 'S1'
    instance_desc = clean_str(body.get('instance_desc')) or (
        f"{resource.get('region') or ''}/{level}/{resource.get('instance_name') or resource.get('cloud_id') or ''}"
    )
    console_client.connect_ds(session_token, ds_body)

    existing = cdm_meta_repo.find_alive_ds_by_host(
        ds_body['configMap']['address'], ds_body['configMap']['port'],
    )
    if existing:
        ds_id = int(existing['id'])
        reused = True
        logger.info(
            '[dmops] register ds reused existing ds_id=%s (host already exists)',
            ds_id,
        )
    else:
        ds_id = console_client.add_ds(session_token, build_add_ds_body(instance_desc, ds_body, env_id))
        reused = False
    return {'ds_id': ds_id, 'reused': reused}
