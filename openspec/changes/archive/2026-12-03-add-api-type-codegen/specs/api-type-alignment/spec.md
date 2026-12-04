# api-type-alignment Specification（变更增量·新能力）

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