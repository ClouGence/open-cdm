"""CloudDM 页面接口 Session 透传测试。"""

import urllib.request
from importlib import import_module

from flask import Flask
import pytest

from app.adapter.clouddm import console_client
from app.util.errors import ApiError


def test_console_client_sends_session_cookie(monkeypatch):
    requests = []

    def fake_urlopen(request, timeout):
        requests.append({'request': request, 'timeout': timeout})

        class FakeResponse:
            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc_value, traceback):
                return False

            def read(self):
                return b'{"code":"1","data":{"success":true}}'

        return FakeResponse()

    monkeypatch.setattr(console_client.urllib.request, 'urlopen', fake_urlopen)
    console_client.connect_ds('session-token', {})

    request = requests[0]['request']
    assert request.get_header('Cookie') == 'dm_session_token=session-token'


@pytest.mark.parametrize('service_name', ['backup_drill_service', 'instance_service'])
def test_missing_session_cookie_returns_401(service_name):
    service = import_module(f'app.service.{service_name}')
    app = Flask(__name__)

    with app.test_request_context('/'):
        with pytest.raises(ApiError) as exc:
            service._current_session_token()

    assert exc.value.http_status == 401
    assert exc.value.message == 'dm_session_token cookie missing'
