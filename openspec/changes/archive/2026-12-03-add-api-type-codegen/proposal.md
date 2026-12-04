# Proposal: add-api-type-codegen

## Why

AGENTS.md 已立硬规则：前后端数据类型必须自动对齐，前端禁止手写猜测后端字段，改后端必须同变更连带更新前端类型。现状差距：`frontend/src/lib/todayApi.ts` 的 `TodayData` 接口为手写（虽已逐字段核对无漂移），类型生成工具链不存在——第 4 单元起将新增统计端点，手写类型会持续累积漂移风险。

本变更引入最小 codegen 工具链（后端 OpenAPI 暴露 + 前端 openapi-typescript 生成），替换手写类型为生成类型别名，**零业务行为改动**；此后第 4 单元等新端点类型直接生成。

## What Changes

- **后端 OpenAPI 暴露**：pom 新增 `springdoc-openapi-starter-webmvc-api`（**不含 swagger-ui**，YAGNI），自动暴露 `GET /v3/api-docs`（OpenAPI 3 JSON，覆盖 health / today / check-in 三端点与 DTO schema）。
- **nullable 语义入 schema**：record 组件加 `@Schema(nullable = true)` + `requiredMode = REQUIRED`（record 默认不生成 required 列表，会导致生成类型全可选）；配置锁定 OpenAPI 3.1。**实证发现**：springdoc 2.8.17 在 3.1 下对可空对象字段（$ref）产出 `{type:"null", $ref}` 混合形态，openapi-typescript 忽略之→goal 丢 null；3.0 下 $ref 并列 nullable 被规范忽略；jakarta @Nullable 会污染被引用类型；类型级 nullable 与 resolve-schema-properties 均无效。故新增**通用 OpenApiCustomiser**（约 30 行）：凡 $ref 属性带 null 语义者规范化为 `anyOf[$ref, {type:"null"}]`，codegen 正确生成 `| null`。
- **前端生成脚本**：devDependency `openapi-typescript`；package.json 新增 `gen:api` 脚本（从运行中的后端 /v3/api-docs 生成 `src/lib/api-schema.d.ts`，**生成物提交进仓库**，日常 build 不依赖后端在线）。
- **替换手写类型**：`todayApi.ts` 删除手写 `TodayData` 接口，改为 `components['schemas']['TodayResponse']` 别名（导出名不变，组件与测试零改动）；`checkIn` 返回类型改用生成的 `TodayView`。
- **AGENTS.md 同步**：类型对齐小节过渡条款（工具链就位前逐字段核对）替换为正式流程（改后端 → 同变更跑 `npm run gen:api` → 测试与构建绿）。

**不做**：swagger-ui 页面、其他语言 codegen、CI 集成、漂移自动检查脚本、任何业务端点/DTO 字段改动。

## Impact

- **specs**：新增能力 `api-type-alignment`（OpenAPI 暴露与 nullable 语义、前端类型生成、同变更连带更新三条 Requirement）。
- **代码**：backend `pom.xml`（springdoc 2.8.17）+ `TodayResponse.java`（注解）+ 新增 `OpenApiNullabilityConfig`（通用 customiser）+ `application.yml`（3.1 锁定）+ 新增 `ApiDocsTest`；frontend `package.json`、`src/lib/api-schema.d.ts`（生成物）、`src/lib/todayApi.ts`（类型别名替换）；文档 `AGENTS.md`。
- **破坏性变更**：无。API 路径/字段/行为零改动；`TodayData` 导出名保留，36 个前端测试与 17 个后端测试保持绿；生成类型与手写类型语义逐字段等价（含 null）。
- **风险**：① 生成需后端在线——脚本注释与 AGENTS.md 写明前置条件；② springdoc 版本需与 Boot 3.5 兼容（选 2.8.x，任务内以真实测试验证）；③ 全上下文测试依赖本地 MySQL（环境已具备）。