"""RDS 实例列表与详情接口。"""

from flask import Blueprint

from app.service import instance_service
from app.util.web import params, response

bp = Blueprint('instance', __name__, url_prefix='/v1')

_RESOURCE_TYPES = {'RDS_INSTANCE', 'REDIS_INSTANCE'}


@bp.get('/instances')
def list_instances():
    account_id = params.query_int('account_id', 0, minimum=1)
    region = params.query_str('region')
    keyword = params.query_str('keyword')
    status = params.query_str('status')
    resource_type = params.query_str('resource_type') or 'RDS_INSTANCE'
    if resource_type not in _RESOURCE_TYPES:
        return response.error_response(
            code=response.CODE_BAD_REQUEST,
            user_message='不支持的资源类型',
            message=f'unsupported resource_type: {resource_type}',
        )
    page = params.query_int('page', 1, minimum=1)
    page_size = params.query_int('page_size', 20, minimum=1, maximum=100)
    data = instance_service.list_instances(
        account_id=account_id,
        region=region,
        keyword=keyword,
        status=status,
        page=page,
        page_size=page_size,
        resource_type=resource_type,
    )
    return response.success_response(data=data)


@bp.get('/instances/disk-usage')
def instance_disk_usage():
    account_id = params.query_int('account_id', 0, minimum=1)
    items = params.query_str('items')
    data = instance_service.disk_usage(account_id, items)
    return response.success_response(data=data)


@bp.get('/instances/<instance_id>')
def get_instance_detail(instance_id: str):
    account_id = params.query_int('account_id', 0, minimum=1)
    region = params.query_str('region')
    data = instance_service.get_instance_detail(account_id, region, instance_id)
    return response.success_response(data=data)


# ---- 注册到 CloudDM（实例列表操作列入口）----

@bp.get('/instances/<instance_id>/register-ds/prefill')
def instance_register_ds_prefill(instance_id: str):
    """注册弹窗预填：实例连接地址/端口/引擎映射/默认描述。"""
    account_id = params.query_int('account_id', 0, minimum=1)
    region = params.query_str('region')
    resource_type = params.query_str('resource_type') or 'RDS_INSTANCE'
    if resource_type not in _RESOURCE_TYPES:
        return response.error_response(
            code=response.CODE_BAD_REQUEST,
            user_message='不支持的资源类型',
            message=f'unsupported resource_type: {resource_type}',
        )
    data = instance_service.register_ds_prefill(account_id, region, instance_id, resource_type)
    return response.success_response(data=data)


@bp.post('/instances/<instance_id>/register-ds/test')
def instance_register_ds_test(instance_id: str):
    """测试连接（connectDs 真实建连，不落库）。"""
    account_id = params.query_int('account_id', 0, minimum=1)
    region = params.query_str('region')
    body = params.json_body()
    resource_type = params.query_str('resource_type') or 'RDS_INSTANCE'
    if resource_type not in _RESOURCE_TYPES:
        return response.error_response(
            code=response.CODE_BAD_REQUEST,
            user_message='不支持的资源类型',
            message=f'unsupported resource_type: {resource_type}',
        )
    data = instance_service.register_ds_test(account_id, region, instance_id, resource_type, body)
    return response.success_response(data=data)


@bp.post('/instances/<instance_id>/register-ds/submit')
def instance_register_ds_submit(instance_id: str):
    """提交新增（addDs 或复用），dsId 回写 ops_resource.cdm_ds_id。"""
    account_id = params.query_int('account_id', 0, minimum=1)
    region = params.query_str('region')
    body = params.json_body()
    resource_type = params.query_str('resource_type') or 'RDS_INSTANCE'
    if resource_type not in _RESOURCE_TYPES:
        return response.error_response(
            code=response.CODE_BAD_REQUEST,
            user_message='不支持的资源类型',
            message=f'unsupported resource_type: {resource_type}',
        )
    data = instance_service.register_ds_submit(account_id, region, instance_id, resource_type, body)
    return response.success_response(data=data)
