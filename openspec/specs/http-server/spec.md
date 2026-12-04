# http-server Specification

## Purpose

后端 HTTP 服务基座：Spring Boot 应用可启动、对外提供健康检查端点、对未知路径返回规范的 404。这是所有后续业务能力依赖的最小服务框架。

## Requirements

### Requirement: 服务启动并监听约定端口

后端应用 SHALL 在启动后于端口 8080 提供 HTTP 服务，端口可通过配置 `server.port` 覆盖。

#### Scenario: 默认端口启动

- **WHEN** 以默认配置启动后端应用
- **THEN** 应用在 8080 端口接受 HTTP 请求

### Requirement: 健康检查端点

服务 SHALL 提供 `GET /api/health` 端点，返回 HTTP 200 与 JSON  body `{"status":"UP"}`，且不依赖数据库可用性。

#### Scenario: 健康检查成功

- **WHEN** 客户端发送 `GET /api/health`
- **THEN** 响应状态码为 200，Content-Type 为 application/json，body 中 `status` 字段值为 `"UP"`

#### Scenario: 数据库不可用时健康检查仍可用

- **WHEN** 数据库连接不可用，客户端发送 `GET /api/health`
- **THEN** 响应仍为 200 且 `status` 为 `"UP"`（该端点不检查数据库）

### Requirement: 未知路径返回 404

服务 SHALL 对未定义的请求路径返回 HTTP 404，且不泄露堆栈或内部实现细节。

#### Scenario: 请求不存在的路径

- **WHEN** 客户端发送 `GET /api/not-exist`
- **THEN** 响应状态码为 404，响应体不包含异常堆栈