"""CloudDM console 出向调用（登录态透传）。

dmops 回调 console 的页面接口（/api/entry/**）时透传用户浏览器请求带来的
Cookie，仅内存使用不落库不打印。CloudDM 4.8.0 起页面登录使用服务端
Session，回调时透传 `dm_session_token` Cookie。
"""
