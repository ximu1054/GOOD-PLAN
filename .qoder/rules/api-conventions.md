# 接口约定（api-conventions）

对 `backend/` 对外端点与 `frontend/` 接口调用两侧同时生效。字段级契约以 `openspec/specs/` 与 `openspec/shared-contract-baseline.md` 为准，本文件管形式与联动。

## 1. 路径

- 除健康检查 `GET /api/health` 外，所有端点挂在 `/api/home/**`（现状 8 个端点均如此）。
- 资源用复数名词：`/api/home/goals`；动作作为子路径：`/api/home/goals/{id}/archive`、`/api/home/nudge/dismiss`、`/api/home/nudge/settings`。
- **禁止**：把动词当资源名（如 `/getGoals`）；路径里带 `userId`；擅自引入版本前缀（当前无 `/v1`）。

## 2. 方法与状态码

| 场景 | 方法 | 状态码 |
| --- | --- | --- |
| 查询 | GET | 200 |
| 创建资源 | POST | 201（如 `POST /api/home/goals`） |
| 幂等更新 / 动作 | PUT | 200（如归档、提醒设置、打卡回写） |
| 执行类动作 | POST | 200（如 checkup） |
| 参数非法 | — | 400 |
| 资源不存在 | — | 404 |
| 业务冲突 | — | 409（如已有 active 目标） |

- 业务错误不得统一包成 500；错误响应不暴露堆栈、SQL、内部类名。

## 3. 请求与响应体

- 一律 JSON；请求体用 `record` + `@RequestBody`（如 `GoalCreateRequest`、`CheckInRequest`）。
- 响应**禁止**直接返回实体：必须用 `XxxResponse` record，不暴露 `userId` 等内部字段（见 `GoalResponse` 注释）。
- 字段命名 camelCase；日期字段为 `"yyyy-MM-dd"` 字符串（DTO 用 `String`），时间戳用 `LocalDateTime`（ISO 格式）。
- 列表响应包一层对象（如 `GoalsResponse { activeGoal, archivedGoals }`），不裸返数组，便于后续加字段。

## 4. 可空与必填标注

- 必填字段：`@Schema(requiredMode = Schema.RequiredMode.REQUIRED)`（record 默认不生成 required 列表，不标注就会变可选）。
- 可空字段：`@Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)`。
- 可空对象字段（`$ref`）由 `OpenApiNullabilityConfig` 统一规范化为 `anyOf[$ref, {type:"null"}]`，前端生成 `T | null`；**禁止**把该配置改成硬编码 DTO 名。

## 5. schema 名唯一（重要）

springdoc 按**类名**生成 `components.schemas.<Name>`，同名不同结构会互相覆盖，直接搞乱前端生成物。新 DTO 必须避开下列已占用名称：

`GoalView`、`TodayView`、`DayCell`、`NudgeView`、`BackfillRequest`、`BackfillResponse`、`GoalResponse`、`GoalsResponse`、`GoalCreateRequest`、`GoalCheckupResponse`、`GoalWarning`、`ProgressResponse`、`MonthHeatmap`、`MonthDay`、`WeekPoint`、`ReviewResponse`、`ReviewWeekView`、`AssistantAskRequest`、`AssistantTurn`、`AssistantFrame`、`TodayResponse`、`StatsResponse`、`RejoinResponse`、`NudgeResponse`、`NudgeSettingsRequest`、`CheckInRequest`、`WeatherResponse`

嵌套 record 以内部类名生成（如 `ProgressResponse.MonthDay` → `MonthDay`、`AssistantAskRequest.AssistantTurn` → `AssistantTurn`），命名时同样要查重。

上表共 27 个，与 `openspec/shared-contract-baseline.md` 1.5 逐一对应（**以基线为权威源**）。新增 DTO 的变更归档时必须同步本表与基线 1.5；此前本表漏记 8 个已占用名（补签 2 个、目标体检 1 个、复盘 2 个、助手 3 个），2026-12-08 经用户确认补齐；2026-12-09 按 add-weather-badge 归档增 `WeatherResponse`。

## 6. 前后端联动

- 后端 DTO 或端点有变 → 同一次变更内执行 `cd frontend; npm run gen:api`（需 8080 在线）→ 前端类型别名随之更新 → `npm test` 与 `npm run build` 通过；生成物随变更提交。
- 前端每个资源一个 `xxxApi.ts`；URL 写相对路径 `/api/...`（Vite 代理到 8080），业务状态码转中文提示。
- **禁止**前端手写字段或猜类型；**禁止**只改后端不更新生成物。

## 7. 兼容性

- 不删除已被前端使用的字段或端点；确需变更时在同一次变更里同步改前端，并说明影响面。
- 新增查询参数必须先写进提案（如进度页区间参数），不临时加"顺手参数"。
