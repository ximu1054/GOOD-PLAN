# api-type-alignment Specification

## Purpose

前后端类型自动对齐工具链：后端暴露 OpenAPI 契约，前端类型从契约生成，禁止手写猜测后端字段；改后端必须同变更连带更新前端类型。

## Requirements

### Requirement: OpenAPI 契约暴露

后端 SHALL 暴露 `GET /v3/api-docs`（OpenAPI 3.1 JSON），覆盖全部 REST 端点与 DTO schema；业务上可空的字段 SHALL 以 null 语义进入 schema（nullable=true、type 含 null、或 anyOf/allOf 包裹均认），且字段必 present 性以 required 列表表达；可空对象字段经通用 customiser 规范化为 codegen 可识别形态。不提供 swagger-ui 页面。

#### Scenario: 拉取契约

- **WHEN** 请求 GET /v3/api-docs
- **THEN** 返回 200，paths 含 /api/health、/api/home/today、/api/home/check-in
- **AND** components.schemas 含 TodayResponse / TodayView / GoalView / CheckInRequest

#### Scenario: 可空字段语义

- **WHEN** 检查 TodayResponse.goal 与 GoalView.anchor 的 schema
- **THEN** 二者表达 null 语义（属性本身或其引用 schema 上）
- **AND** TodayResponse.required 含 goal 与 today（字段必 present）
- **AND** 生成的前端类型对应字段含 null 联合且非可选

### Requirement: 前端类型从契约生成

前端 API 类型 SHALL 由 `npm run gen:api`（openapi-typescript）从运行中后端的 /v3/api-docs 生成至 `src/lib/api-schema.d.ts`（生成物提交进仓库）；业务代码 SHALL 以 `components['schemas'][*]` 别名引用，禁止手写后端字段接口。

#### Scenario: 重新生成

- **WHEN** 后端在线时执行 npm run gen:api
- **THEN** src/lib/api-schema.d.ts 更新为最新契约类型
- **AND** 日常 npm test / npm run build 不要求后端在线

#### Scenario: 业务引用生成类型

- **WHEN** 检查 todayApi.ts 的类型定义
- **THEN** TodayData 为 components['schemas']['TodayResponse'] 别名
- **AND** 不存在手写的后端字段 interface

### Requirement: 同变更连带更新

修改后端接口或 DTO 的变更 SHALL 在同一次变更内重新生成前端类型，并通过前端测试与构建后才可归档；不允许只改后端。

#### Scenario: 后端 DTO 变更

- **WHEN** 某变更新增或修改后端端点/DTO 字段
- **THEN** 该变更内执行 npm run gen:api 更新 api-schema.d.ts
- **AND** npm test 与 npm run build 全绿作为归档前置条件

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

#### Scenario: 计划流式端点的帧类型可生成

- **WHEN** 后端在线并拉取 `GET /v3/api-docs`
- **THEN** `paths["/api/home/assistant/plan/draft"].post` 的 200 响应 content 含 `text/event-stream`，其 schema 解析后有 `type` 与 `text` 两个属性（与 reply 共用 `AssistantFrame`）
- **AND** `components.schemas` 含 `PlanDraftRequest` / `PlanProposalRequest` / `PlanProposalResponse` / `ArchiveRef`

#### Scenario: 计划提案可空字段语义

- **WHEN** 检查 `PlanProposalResponse` 的 schema
- **THEN** `miniAction` / `anchor` / `willArchive` 表达 null 语义（`willArchive` 经 anyOf 包裹 `ArchiveRef`）
- **AND** `required` 含全部五字段（字段必 present）
- **AND** 生成的前端类型对应字段含 null 联合且非可选，业务代码以 `components['schemas']['PlanProposalResponse']` 别名引用

#### Scenario: 意图询问加性可空字段（add-plan-intent-offer）

- **WHEN** 后端在线并拉取 `GET /v3/api-docs`
- **THEN** `AssistantAskRequest.skipPlanIntent` 与 `AssistantFrame.planOffer` 表达 null 语义且进各自 `required`
- **AND** 生成的前端类型为 `boolean | null` 且非可选；前端消费 planOffer 仍经 `components['schemas']['AssistantFrame']` 别名，不手写字段