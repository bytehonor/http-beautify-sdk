# http-beautify-sdk

基于 Spring `RestClient`（默认 JDK `HttpClient`）的 HTTP 客户端封装。

## GOAWAY 重试策略

HTTP/2 服务端会周期性发送 `GOAWAY` 轮转连接，JDK 17 `HttpClient` 收到后不会重试。SDK 对
**仅限协议层 GOAWAY** 的瞬时错误做一次重试：

- 仅识别 JDK `HttpClient` 的 HTTP/2 GOAWAY 错误：异常链中的 `IOException` 消息为
  `GOAWAY received` 或以 `: GOAWAY received` 结尾；
- 仅对幂等 `GET` 请求（含 `download`）生效；`POST`/`PUT`/`upload` 永不重试；
- 非 2xx 状态码、超时、连接重置、DNS 失败等其他异常一律不重试；
- 重试前会重新构建请求（新 spec），不复用上一次请求对象；
- 默认重试 1 次，可通过 `HttpBeautifyConfig.Builder.goAwayRetry(0)` 关闭（只允许 0 或 1）。
