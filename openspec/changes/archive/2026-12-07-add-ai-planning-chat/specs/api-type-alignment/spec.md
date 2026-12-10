# api-type-alignment Specification（变更增量）

> 合入时在 `openspec/specs/api-type-alignment/spec.md` 追加本 Requirement（新增，不替换既有三条）。
> 理由：本能力引入 `text/event-stream` 流式端点，其推送体不是普通 JSON 响应，自动收录不到生成物里；而"前端类型只来自生成物、禁止手写字段"是全项目硬规则。本条把这类响应体纳入同一硬规则，**不是**为将来预留的扩展点。

## Requirements

### Requirement: 非普通响应体（流式）的类型来源

后端若提供响应体为分帧推送（如 `text/event-stream`）的端点，其**请求体 DTO 与每一帧的负载 DTO** SHALL 通过显式 OpenAPI 声明进入 `components.schemas`，并使该端点 200 响应的对应 media type 引用到帧 schema；前端消费这些结构时 SHALL 仍以 `components['schemas'][*]` 别名引用，SHALL NOT 手写推送体的字段结构或 interface。帧负载中可空的字段 SHALL 按既有可空写法标注（由 `OpenApiNullabilityConfig` 规范化）。

#### Scenario: 流式端点的帧类型可生成

- **WHEN** 后端在线并拉取 `GET /v3/api-docs`
- **THEN** `paths["/api/home/assistant/reply"].post` 的 200 响应 content 含 `text/event-stream`，其 schema 解析后有 `type` 与 `text` 两个属性
- **AND** `components.schemas` 含 `AssistantFrame` / `AssistantAskRequest` / `AssistantTurn`
- **AND** `AssistantFrame.text` 表达 null 语义

#### Scenario: 前端不手写推送体

- **WHEN** 检查 `assistantApi.ts` 的帧类型定义
- **THEN** 帧类型为 `components['schemas']['AssistantFrame']` 别名
- **AND** 不存在手写的推送体 interface 或 `any` 断言
