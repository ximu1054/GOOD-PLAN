# 前后端并行开发契约（worktree 隔离协作层）

> **版本**：v1.5 · 2026-12-08
> **适用**：`frontend/` 与 `backend/` 拆入独立 git worktree 物理隔离后，任何涉及两端接口的变更提案与实现。
> **约束力**：**强制**。双方并行开发期间只认本契约；与本契约冲突的临时约定无效。
> **上位法**：[shared-contract-baseline.md](shared-contract-baseline.md)。本文件只管「跨 worktree 协作层」，不重定义基线事实；两者冲突以 baseline 为准。
> **依据**：`.qoder/rules/api-conventions.md`、baseline 第 1 节、`backend/src/main/java/com/kuajing/backend/**` 与 `frontend/src/lib/**` 代码实况（2026-12-05 由 backend-agent / frontend-agent 分别起草并交叉核实）。

---

## 0. 怎么用这份文档

1. 写涉及接口的新提案时，`design.md` 的「契约对照」节除 baseline 外，还需对照本文件第 1–10 节。
2. 并行开发期间，任何一节条款要改 → 走第 11 节的契约变更流程，**不允许先写代码后补契约**。
3. 第 12 节为待用户裁决项，裁决前按「双方倾向」执行，裁决后修订本文件并提升版本号。

---

## 1. 命名规范

| 条款 | 内容 | 依据 |
| --- | --- | --- |
| 1.1 | 响应 DTO 一律 `XxxResponse`、请求 DTO 一律 `XxxRequest`，Java `record`；嵌套 record 以内类名进 OpenAPI（如 `ProgressResponse.MonthDay` → `MonthDay`） | api-conventions §3/§5 |
| 1.2 | 新 schema 类名必须对照 baseline 1.5 + api-conventions §5 的已占用名单查重（快照见附录 A），禁止撞名 | baseline 1.5 |
| 1.3 | JSON 字段一律 camelCase；数据库列 snake_case 只到实体层为止，不外泄到 DTO/契约 | api-conventions §3、代码实况 |
| 1.4 | 布尔字段 DTO/JSON 去 `is` 前缀（`is_downgraded` → `downgraded`）；现状 `checkedIn / backfilled / broken / due / enabled` 均遵守 | `CheckInService`、`TodayResponse` 实况 |
| 1.5 | 端点：除 `GET /api/health` 外全部挂 `/api/home/**`；资源用复数名词、动作为子路径；禁止动词当资源名、禁止路径带 userId、禁止 `/v1` 前缀 | api-conventions §1 |
| 1.6 | Java 侧：Service 方法名与业务动作对齐（`create / archive / list / checkup / dismiss / setEnabled`）；Repository 只允许 Spring Data 派生查询命名；主目标口径 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")` 是唯一权威 | `.qoder/rules/backend.md`、baseline 1.2 |
| 1.7 | **冻结规则**：契约名（schema 名 / 端点 / 字段 / 前端函数名）写入本文件后即冻结，改名属破坏性变更，必须走第 11 节流程，不允许「顺手改名」 | 本契约新增（worktree 隔离后两侧代码分离，改名无法靠同变更连带发现） |

## 2. 数据格式细节

| 条款 | 内容 | 依据 |
| --- | --- | --- |
| 2.1 | 日期语义一律 `LocalDate`，序列化统一目标为 OpenAPI `type: string, format: date`（JSON 线上格式 `"yyyy-MM-dd"`，前端生成类型仍是 `string`）。存量裸 `String` 字段（`DayCell.date` / `MonthDay.date` / `RejoinResponse.lastCheckInDate`）在后续合流中逐步归一，不强制一次性改码 | baseline C5、Q1 |
| 2.2 | 时间戳用 `LocalDateTime`（ISO-8601，不带时区后缀）。DATETIME 入库为 UTC 属现状（baseline 1.9），本契约不引入新时区处理；**前端禁止把 ISO 串再按时区换算展示** | baseline 1.9 / C5 |
| 2.3 | 可空标注唯一写法：`@Schema(nullable = true, requiredMode = REQUIRED)`；必 present 字段同样标 `REQUIRED`（record 默认不生成 required 列表）。可空对象 `$ref` 由 `OpenApiNullabilityConfig` 通用规范化为 `anyOf[$ref, {type:"null"}]` → 前端生成 `T \| null`；后端承诺不改该配置为硬编码 DTO 名 | baseline 1.6、api-conventions §4 |
| 2.4 | `ratePercent` 为 0–100 的整数（`int`，`round(checkedDays*100/dueDays)`）；前端直接按百分比展示，不乘 100、不再取整。天数类 `checkedDays / dueDays / missedDays` 均 `int`，可为 0、不为负 | `StatsService` 第 51–53 行 |
| 2.5 | 空集合返回 `[]` 不返回 `null`（现状 `archivedGoals / warnings / trend / days` 均遵守）；「无对象」用 `null` + nullable（现状 `TodayResponse.goal`、`NudgeResponse.nudge`、`GoalsResponse.activeGoal`） | 各 DTO 实况 |
| 2.6 | 后端承诺**不用 4xx 表达「业务上为空」**：查询无对象一律 200 + `null`/`[]`（现状 `GET /today` 无目标即 200 + `goal:null`）；只有写操作才用 409。这是第 7 节四态字典成立的前提 | `TodayService`、`CheckInService` 实况 |

## 3. 分页约定

- **现状声明**：MVP 全部接口无分页、全量返回。三个最接近列表的字段——`GoalsResponse.archivedGoals`（单用户归档数有限）、`StatsResponse.days`（自然月上界 31 项）、`ProgressResponse.trend`（`weeks` 参数 1–52 封顶、越界回落 8，见 `ProgressService`）——**未经契约变更不得改成分页响应**。
- **将来引入分页时一律采用 Spring Data 风格**：
  - 请求：query 参数 `?page=0&size=20&sort=createdAt,desc`；`page` 从 **0** 起、`size` 上限 100、缺省 `page=0&size=20`。
  - 响应：新 schema `XxxPage { content, page, size, totalElements, hasNext }`；**不直接序列化 Spring 的 `Page`**（其 JSON 形状跨 Boot 版本变过，且泄漏 `numberOfElements` 等冗余字段）；不引入 cursor。
  - 理由：`page` 0 基与 Spring Data 一致、后端无翻译层；`hasNext` 足够将来接无限翻页。
- 分页参数新增必须先写进提案（api-conventions §7「不临时加顺手参数」）。

## 4. 统一响应信封

- **裁决：不引入 `code/message/data` 信封**。
  - 成功响应维持**裸 DTO**：OpenAPI schema 与前端类型一一对应（`TodayResponse` 就是 body 本身），信封会让生成的 `d.ts` 全部套一层壳，且 `code/msg` 外层不进 `components.schemas`，破坏「类型只来自生成物」硬规则。
  - 动作类 `PUT`（`/nudge/dismiss`、`/nudge/settings`）允许 200 空 body，前端承诺不解析 body。
- **错误 body 冻结为 RFC 9457 ProblemDetail 的子集 `{ status, detail }`**（Boot 3 对 `ResponseStatusException` 的默认输出，`application/problem+json`）；其余字段（`type/title/instance`）前端不消费、后端不保证存在。
- `detail` 定位为**排障线索，不是展示文案**——前端不得渲染 `detail` 原文（依据既有决策「后端错误响应不带文案，前端按状态码映射提示」）。现状 `detail` 带中文属 Spring 默认行为，是否清掉见 Q2，裁决前维持现状。
- 后端承诺**不新增 `@ControllerAdvice` 把错误改成自定义形状**，除非走第 11 节流程——前端全部按 HTTP 状态码分支，改信封是双边破坏性变更。
- 例外：`GET /api/health` 返回 `{ "status": "UP" }` 的裸 Map，不纳入契约约束。

## 5. 错误码表

### 5.1 后端错误分支（穷举，依据 `ResponseStatusException` 全量 grep）

| 状态码 | 触发场景 | 出处 |
| --- | --- | --- |
| 400 | 目标名为空 | `GoalService` 第 53 行 |
| 400 | 目标名 / 最小动作 / 锚点超 255 字符 | `GoalService` 第 56 行 |
| 400 | 补签未来日 | `CheckInService` 第 51 行 |
| 400 | 补签今天 | `CheckInService` 第 54 行 |
| 400 | 补签日早于目标创建日 | `CheckInService` 第 57 行 |
| 400 | 助手提问 `message` 去首尾空白后为空（含 null） | `AssistantService.normalizeMessage` 第 63–64 行 |
| 400 | 计划草案 `goalText` 去首尾空白后为空（含 null） | `PlanService.normalize` |
| 400 | 计划提案 `goalText` 或 `planText` 去首尾空白后为空（含 null） | `PlanService.proposal` |
| 404 | 现状代码**无主动 404**，仅路径不存在时 Spring 默认 404；将来「资源 id 不存在」改抛 404 需走契约变更（Q3） | — |
| 409 | 已有 active 目标仍创建 | `GoalService` 第 59 行 |
| 409 | 归档：目标不存在或已归档（共用同一 409） | `GoalService` 第 77–78 行 |
| 409 | 打卡 / 补签时无进行中目标 | `CheckInService` 第 33 / 49 行 |
| 409 | 补签日已打卡 | `CheckInService` 第 60 行 |
| 500 | 未捕获异常兜底；错误响应禁暴露堆栈、SQL、内部类名 | `.qoder/rules/backend.md` §3 |

- 不引入业务错误码字段（如 `code: "GOAL_ALREADY_ACTIVE"`）：单用户 MVP 每个「端点 + 状态码」组合的触发场景 ≤ 2，按端点 + status 即可映射文案；将来同一状态码需区分 ≥3 场景再提案，届时用 ProblemDetail `properties` 扩展位，不破坏第 4 节。
- 上表为**穷举承诺**：后端新增错误分支必须先更新本表并通知前端，否则前端映射漏 branch 的责任在后端。

### 5.2 前端「状态码 / 异常 → 中文提示」映射（现状抄录）

| 函数 / URL | 分支 | 提示 | 出处 |
| --- | --- | --- | --- |
| `getToday` / GET `/api/home/today` | 非 2xx | `请求失败：${status}` | todayApi 第 11 行 |
| `checkIn` / POST `/api/home/check-in` | 409 | 还没有进行中的目标，先去创建一个 | todayApi 第 24 行 |
| | 其它非 2xx | 打卡失败，请重试 | todayApi 第 27 行 |
| `backfillCheckIn` / POST `/api/home/check-in/backfill` | fetch 抛异常 | 补签失败，请重试 | todayApi 第 41 行 |
| | 409 | 这天已经打过卡了，刷新后再试 | todayApi 第 45 行 |
| | 400 | 这天不能补签，刷新后再试 | todayApi 第 49 行 |
| | 其它非 2xx | 补签失败，请重试 | todayApi 第 52 行 |
| `getGoals` / GET `/api/home/goals` | 网络 / 非 2xx | 加载失败，请稍后重试 | goalsApi 第 19–21 行 |
| `createGoal` / POST `/api/home/goals` | 409 | 已有进行中目标，请先归档 | goalsApi 第 45 行 |
| | 其它 | 提交失败，请重试 | goalsApi 第 33/48 行 |
| `archiveGoal` / PUT `/api/home/goals/{id}/archive` | 409 | 目标已归档或不存在，刷新后再试 | goalsApi 第 59 行 |
| | 其它 | 归档失败，请重试 | goalsApi 第 62 行 |
| `checkupGoal` / POST `/api/home/goals/checkup` | 网络 / 非 2xx | 提交失败，请重试 | goalsApi 第 27/33 行 |
| `getStats` / GET `/api/home/stats` | 非 2xx | `请求失败：${status}` | progressApi 第 9 行 |
| `getProgress` / GET `/api/home/progress` | 非 2xx | `请求失败：${status}` | progressApi 第 17 行 |
| `getNudge` / `dismissNudge` / `setNudgeEnabled` | 非 2xx | `请求失败：${status}` | nudgeApi 第 8/16/27 行 |
| `getRejoin` / GET `/api/home/rejoin` | 非 2xx | `请求失败：${status}` | rejoinApi 第 8 行 |
| `askAssistant` / POST `/api/home/assistant/reply` | 非 2xx / 无响应体 | 发送失败，请重试 | assistantApi 第 29 行 |
| | fetch 抛异常（网络不可达） | 发送失败，请重试 | assistantApi 第 52–53 行 |
| | 流结束但未收到 `end` 帧（截断） | 发送失败，请重试 | assistantApi 第 51 行 |
| `requestPlanDraft` / POST `/api/home/assistant/plan/draft` | 非 2xx / 无响应体 / 网络异常 / 无 `end` 帧 | 发送失败，请重试（与 askAssistant 同口径） | assistantApi |
| `requestPlanProposal` / POST `/api/home/assistant/plan/proposal` | 非 2xx / 网络异常 | 发送失败，请重试 | assistantApi |
| `executePlan`（编排，复用 goals 接口） | 归档失败 | 归档失败，请重试（透传 archiveGoal） | assistantApi |
| | 无归档时创建失败 | 提交失败，请重试（透传 createGoal） | assistantApi |
| | 归档已成功而创建失败 | 已归档旧目标但创建失败，请重试创建（重试只补创建） | assistantApi `ARCHIVE_THEN_CREATE_FAILURE` |

- 助手三种失败情形**共用同一句文案**（不分支、不回显裸状态码）：已收到的半句由调用方保留并一次性补齐，详见 `specs/ai-planning-chat`「逐段呈现与在途、失败态」。

- **流程约束**：新状态码或新提示文案必须**先进本表（对应变更提案），再落 `xxxApi.ts` 代码**；代码不得先于契约出现新的 `res.status === xxx` 分支。
- 已知不一致点：8 个读取函数仍回显裸 `请求失败：${status}`，与 `goalsApi` 的友好文案不统一，是否收敛见 Q5。

## 6. 幂等

| 条款 | 内容 | 依据 |
| --- | --- | --- |
| 6.1 | **不引入 `Idempotency-Key` 请求头**：单用户、单 active 目标、打卡以 `(goal_id, actual_date)` 为业务唯一键，天然幂等已由查询层实现；引入幂等键需存储与过期策略，违背 YAGNI | `CheckInService` 第 34–41 行 |
| 6.2 | `POST /check-in`：同日重复提交复用同一行覆写，结果同为 `{ checkedIn: true, downgraded }`，**可安全重试**；第二次提交的 `downgraded` 覆写第一次属产品语义（改选降级），非 bug | `CheckInService` 第 34–41 行 |
| 6.3 | `POST /check-in/backfill`：重复提交第二次抛 409「这天已经打过卡了」——语义是「目的已达成」，前端映射为刷新而非报错弹窗 | `CheckInService` 第 59–61 行、todayApi 第 43–45 行 |
| 6.4 | `POST /goals`：第二次 409「已有进行中目标」，属显式防重设计，非幂等 | `GoalService` 第 58–60 行 |
| 6.5 | `PUT /nudge/dismiss`、`PUT /nudge/settings`：天然幂等更新。`PUT /goals/{id}/archive` 重复归档抛 409——维持现状（Q3），前端把该 409 映射为「刷新后再试」 | `GoalService` 第 76–78 行 |
| 6.6 | 前端防重靠 **UI 在途禁用**（`disabled={submitting}` 等，见 TodayFocus / NudgeCard / GoalsTab / ProgressPage 实况），不靠幂等键；契约声明**自动重试只发生在幂等读**（`useRemoteData` 的 `retry` 只重取 GET，写操作失败不自动重放） | `useRemoteData.ts` 第 41–43 行 |

## 7. 四段字典（块级四态）

> **措辞纠偏**：本项目文档中的「四段」指已固化 spec 的**块级四态：加载中 / 失败 / 空 / 成功**（`homepage-today-focus` spec「块级四态」Requirement、`homepage-progress-summary` spec、已归档变更 `unify-block-states-and-terms`）。**不是** `idle/loading/error/success`——`useRemoteData` 无 idle 态（初始即 `loading=true`），任何新文档不得用 idle 措辞。

### 7.1 四态 × 数据契约对应表

| 态 | `useRemoteData` 判据 | 数据契约（此态下的数据） | UI 呈现 |
| --- | --- | --- | --- |
| 加载中 | `loading === true` 且首取无 data | 请求 in-flight，无数据 | 灰色骨架块 |
| 失败 | `failed === true` | HTTP 非 2xx，body 按第 4 节 `{ status, detail }`；文案由前端按第 5.2 表映射 | 「加载失败，请稍后重试」+「重试」按钮；重试期间按钮禁用 |
| 空 | `data` 成功返回但业务为空 | 2xx + 裸 DTO，按 7.2 各接口判据 | 空态文案 / 整块隐藏 |
| 成功 | `data` 非空、`loading === false` | 2xx + 完整裸 DTO | 内容 |

前提保证：后端不用 4xx 表达「业务上为空」（2.6），「空」永远发生在 success 之内，由 DTO 字段判定。

### 7.2 各接口「空」的判据（后端改动这些可空语义即契约变更）

| 数据 | 「空」判据 | UI 行为 |
| --- | --- | --- |
| Today | `goal === null`（无 active 目标） | 引导句 + 创建入口 |
| Goals | `activeGoal === null && archivedGoals.length === 0` | 「当前目标」块隐藏 |
| Stats | `dueDays === 0` | 整卡不渲染 |
| Nudge | `enabled === false \|\| nudge === null` | 卡片不出现 |
| Rejoin | `broken === false` | 横幅不出现 |

## 8. 枚举

### 8.1 枚举值字典全集（后端代码实际出现值）

| 字段 | 取值 | 出处 |
| --- | --- | --- |
| `goal.status` | `active` / `archived` | `GoalService` 第 20–21 行常量；baseline C1 |
| `check_in.status` | `done`（唯一值；读取方一律按 `status="done"` 过滤） | `CheckInService` 第 40/67 行 |
| `nudge.type` | `high_risk_alert`（唯一值） | `NudgeService` 第 26 行 |
| `nudge.status` | `pending` / `shown` / `dismissed`（**内部态，不出现在任何响应 DTO，不外泄**） | `NudgeService` 第 27–29 行 |
| `NudgeView.ruleHit` | `weekday:<DayOfWeek大写>`（如 `weekday:MONDAY`）或 `recent_low` | `NudgeService.detectRuleHit` 第 154/160 行 |
| `GoalWarning.code` | `volume_too_large` / `missing_mini_action` | `GoalService.checkup` 第 93/100 行 |
| `AssistantFrame.type` | `chunk`（带文本增量）/ `end`（标记本轮结束，`text` 为 null） | `AssistantFrame` 第 19–20 行常量 |
| `AssistantTurn.role` | `user` / `assistant`（其他值后端裁剪时忽略，不报错） | `AssistantService` 第 77 行 |

### 8.2 约束条款

| 条款 | 内容 |
| --- | --- |
| 8.2.1 | 枚举值只从生成物取；前端禁止在代码里写 `status === 'active'` 之类裸字符串常量做业务分派，除非该值先进本表 |
| 8.2.2 | **新增 / 删改枚举值必须双方确认后才能上线**：提案 → 双方各自确认消费方影响（前端补映射与测试、后端补校验与测试）→ 同一契约版本内合并。单方上线新枚举值视为破坏性变更 |
| 8.2.3 | `NudgeView.content` 文案由后端维护、前端只展示——文案改动**不算**契约变更；`ruleHit` 的 code 改动**算** |
| 8.2.4 | 前端 UI 的「枚举值 → 文案」映射表是前端资产、不进契约，集中放组件层常量（不散在 JSX 三元里），但其键必须与 8.1 取值全集一致，未知值走兜底文案 |
| 8.2.5 | 现状 springdoc 生成物中 `status / ruleHit / code` 均为宽 `string`（无 TS 字面量联合）；是否补 OpenAPI `enum` / `allowableValues` 见 Q4，裁决前维持 `string` + 前端防御 |

## 9. 函数名对齐

### 9.1 冻结对应表（17 端点 / 16 前端函数，2026-12-08 随 `add-case-grounded-plan-flow` 核实）

| 端点 | 前端函数（文件） | 请求 schema | 返回 schema |
| --- | --- | --- | --- |
| GET `/api/health` | 无消费方 | — | 裸 Map（不纳入契约） |
| GET `/api/home/today` | `getToday`（todayApi） | — | `TodayResponse` |
| POST `/api/home/check-in` | `checkIn`（todayApi）※ | `CheckInRequest` | `TodayView` |
| POST `/api/home/check-in/backfill` | `backfillCheckIn`（todayApi） | `BackfillRequest` | `BackfillResponse` |
| GET `/api/home/stats` | `getStats`（progressApi） | — | `StatsResponse` |
| GET `/api/home/progress?weeks=` | `getProgress`（progressApi） | — | `ProgressResponse` |
| GET `/api/home/rejoin` | `getRejoin`（rejoinApi） | — | `RejoinResponse` |
| GET `/api/home/nudge` | `getNudge`（nudgeApi） | — | `NudgeResponse` |
| PUT `/api/home/nudge/dismiss` | `dismissNudge`（nudgeApi） | — | void |
| PUT `/api/home/nudge/settings` | `setNudgeEnabled`（nudgeApi） | `NudgeSettingsRequest` | void |
| GET `/api/home/goals` | `getGoals`（goalsApi） | — | `GoalsResponse` |
| POST `/api/home/goals` | `createGoal`（goalsApi） | `GoalCreateRequest` | `GoalResponse` |
| PUT `/api/home/goals/{id}/archive` | `archiveGoal`（goalsApi） | — | `GoalResponse` |
| POST `/api/home/goals/checkup` | `checkupGoal`（goalsApi） | `GoalCreateRequest` | `GoalCheckupResponse` |
| GET `/api/home/review` | `getReview`（reviewApi） | — | `ReviewResponse` |
| POST `/api/home/assistant/reply` | `askAssistant`（assistantApi） | `AssistantAskRequest` | `AssistantFrame` 帧流（`text/event-stream`，非单一 JSON 响应体） |
| POST `/api/home/assistant/plan/draft` | `requestPlanDraft`（assistantApi） | `PlanDraftRequest` | `AssistantFrame` 帧流（帧契约与 reply 一致，只读） |
| POST `/api/home/assistant/plan/proposal` | `requestPlanProposal`（assistantApi） | `PlanProposalRequest` | `PlanProposalResponse`（只读） |

※ 存量例外：`checkIn` 未带资源后缀（规则上应为 `checkInToday`）。改名连带全部测试桩、收益低，**维持不改**，仅在此标注。

> 执行编排 `executePlan`（assistantApi）不对应新端点：第二次确认后顺序调既有 `archiveGoal` + `createGoal`，零新写库端点（baseline v11）。

### 9.2 命名规则与新接口流程

- 查询 `get<资源>`；创建 `create<资源>`；对已有资源执行动作 `<动词><资源>`（`archiveGoal` / `dismissNudge` / `checkupGoal` / `backfillCheckIn`）。
- 一个资源一个 `xxxApi.ts`，URL 写相对路径 `/api/...`（Vite 代理）。
- **新端点的前端函数名随端点一起写进 9.1 表冻结**——后端提案时就要给出建议函数名，两侧代码后于表落地。这是隔离开发后避免「两边各起一名」的唯一手段。

## 10. Mock 约定（契约快照 + 本地生成）

| 条款 | 内容 | 依据 / 差距 |
| --- | --- | --- |
| 10.1 | `GET /v3/api-docs`（springdoc，OpenAPI 3.1）是**唯一契约源**；前端类型只允许来自它，禁止手写或猜测字段 | baseline 1.6、AGENTS.md 硬规则 |
| 10.2 | 每次契约冻结 / 变更时，后端导出快照：`curl http://localhost:8080/v3/api-docs > openapi.json`（临时端口 `--server.port=` 亦可），提交至 `openspec/contracts/openapi.json`（Q6 裁决前默认此位置）；**禁止手工编辑快照**，校验方式为「本地起服务后 diff 应为空」 | 现状快照文件不存在，属新增工件 |
| 10.3 | 前端类型生成双入口：`npm run gen:api`（拉在线 8080，现状保留）+ 从本地快照生成（`openapi-typescript <本地json> -o src/lib/api-schema.d.ts`）。脚本落地属代码改动，走后续变更提案 | 现状 `package.json` 的 `gen:api` 只能对在线后端跑（baseline 1.8 端口硬编码） |
| 10.4 | **开发期本地桩**：对冻结 `openapi.json` 跑 mock 服务器（Prism 类），字段 / 类型 / 示例值全部来自契约，前端开发不依赖后端在线；引入工具链须走提案（frontend-conventions「新增依赖先写理由」） | 现状开发期无 mock，全靠 Vite 代理 8080 |
| 10.5 | **测试期维持现状**：`vi.mock` 打桩 `xxxApi` 模块函数、喂 DTO 字面对象；不引入 msw / nock，不与开发期 mock 统一 | `App.test.tsx`、`ProgressSummary.test.tsx` 实况 |
| 10.6 | 后端承诺新 DTO 关键字段补 `@Schema(example = …)`，作为 mock 示例值补充信息源 | 现状全库未使用 `example`，属后端待补债 |
| 10.7 | mock 与真实行为的差异风险不由 mock 本身保证，由第 11 节合流验证兜底 | — |

## 11. 联调流程与验收清单

### 11.1 三阶段流程

1. **契约冻结**：变更前先在本文件落定——端点清单（第 9.1 表）、DTO 字段表（名 / 类型 / 可空 / 枚举值集，第 2 / 8 节）、错误分支表（第 5.1 表），并导出 `openapi.json` 快照提交。
2. **并行开发**：
   - 后端：按冻结契约 TDD 实现，验收标准是**导出的 `/v3/api-docs` 与快照 diff 为空**；
   - 前端：以快照生成类型 + 本地 mock 开发，测试全绿；发现契约缺口（缺字段 / 枚举未声明 / 日期 Format 缺失）→ 走改契约，**不改代码、不自行假设**。
3. **合流验证**：见 11.2 清单，缺一不算合流完成。

### 11.2 合流验收清单（每次合流逐项勾选）

- [ ] 前端对合并后后端重跑 `gen:api`，`git diff src/lib/api-schema.d.ts` 只含已批准的契约变更（重点核对：新增 schema 未撞附录 A 名单、`| null` 增减、`Format:` 标注）
- [ ] 新 DTO schema 名对照附录 A 查重通过
- [ ] 后端 `mvn test` 全绿；前端 `npm test` + `npm run build`（含 `tsc`）全绿
- [ ] 冒烟：第 9.1 表每个端点真实请求一次，核对状态码与关键字段
- [ ] 冒烟场景：today 有 / 无目标两态、check-in 成功 + 409、backfill 成功 + 409 / 400、createGoal 409、archiveGoal 409、stats `dueDays=0` 整卡隐藏、progress `weeks` 参数、nudge `enabled=false`、rejoin `broken=false`
- [ ] 第 5.1 / 8.1 表与代码实况复核无漂移

### 11.3 契约变更

- 任何一方发现契约不够用 → **停下，改本文件 + 重新冻结 + 重导快照**，禁止先写代码后补契约（baseline 第 0 节「不得绕过约定自定格式」）。
- 本文件修订需用户确认，提升版本号并在 13 节登记。

## 12. Open Questions（待用户裁决，裁决前按倾向执行）

| 编号 | 问题 | 双方倾向 |
| --- | --- | --- |
| Q1 | 存量日期字段（`DayCell.date` / `MonthDay.date` / `lastCheckInDate`）是否统一归一为 `LocalDate` + `format: date` | 是，但随后续变更逐步做，不专门发起改码 |
| Q2 | 错误 body 的 `detail` 带中文（Spring 默认行为），是否加 advice 清掉以严格贴合「后端不带文案」 | 不清；契约注明 detail 仅排障、前端禁渲染 |
| Q3 | `PUT /goals/{id}/archive` 对「不存在」与「已归档」共用 409 同文案，是否拆 404 / 409 | 暂不拆（单用户几乎触发不到）；若拆则 404 进 5.1 表、前端加 branch |
| Q4 | 枚举字段是否进 OpenAPI `enum`（allowableValues），使生成物变 TS 字面量联合 | 本期不进——新增枚举值会从运行时问题升级为前端编译失败，反而加重 8.2.2 流程刚性 |
| Q5 | 8 个 GET 的 `请求失败：${status}` 是否统一为「加载失败，请稍后重试」 | 前端倾向统一；属代码改动，走后续提案 |
| Q6 | `openapi.json` 快照存放：主仓 `openspec/contracts/` / 后端仓根 / 第三仓库 | 主仓 `openspec/contracts/`，与 baseline 同处，两 worktree 共享读 |

## 附录 A：已占用 OpenAPI schema 名快照（2026-12-08）

`GoalView`、`TodayView`、`DayCell`、`NudgeView`、`BackfillRequest`、`BackfillResponse`、`TodayResponse`、`StatsResponse`、`RejoinResponse`、`NudgeResponse`、`NudgeSettingsRequest`、`CheckInRequest`、`GoalResponse`、`GoalsResponse`、`GoalCreateRequest`、`GoalCheckupResponse`、`GoalWarning`、`ProgressResponse`、`MonthHeatmap`、`MonthDay`、`WeekPoint`、`ReviewResponse`、`ReviewWeekView`、`AssistantAskRequest`、`AssistantTurn`、`AssistantFrame`、`PlanDraftRequest`、`PlanProposalRequest`、`PlanProposalResponse`、`ArchiveRef`

> 权威名单以 baseline 1.5 + api-conventions §5 为准，本快照仅为并行期的快速查重副本；两处不一致时以规则文件为准并回头修订本附录。

## 13. 修订记录

| 版本 | 日期 | 变更 |
| --- | --- | --- |
| v1 | 2026-12-05 | 初版：由 backend-agent 与 frontend-agent 分别起草并交叉核实；含 12 节契约条款、6 项 Open question、附录 A schema 名快照 |
| v1.1 | 2026-12-05 | 新增 `GET /api/home/review` → `getReview` 冻结对应（9.1）；附录 A 追加 `ReviewResponse` / `ReviewWeekView` |
| v1.2 | 2026-12-05 | 附录 A 补录被漏记的已占用名 `GoalWarning`（`GoalCheckupResponse` 内嵌 record，字段 `{ code, message, suggestion }`，springdoc 按类名独立入 components.schemas）；修正文头版本号与实际修订记录不一致（原写 v1 但已有 v1.1）。**待办**：frontend worktree 的副本仍为 v1.1（且文头误写 v1），本次因工具沙箱只能写 backend 工作区而无法直改，**合流时以本文件为准整体覆盖对侧副本**（整文件级冲突，不做行内合并） |
| v1.3 | 2026-12-07 | 按 `add-ai-planning-chat` 归档（与 baseline v9 同步）：5.1 增空 `message` 的 400 分支；5.2 增 `askAssistant` 三种失败情形共用「发送失败，请重试」的映射；8.1 增 `AssistantFrame.type`（`chunk` / `end`）与 `AssistantTurn.role`（`user` / `assistant`）两个枚举；9.1 冻结行增至 15 端点 / 14 函数（新行 `POST /api/home/assistant/reply` → `askAssistant`，返回为帧流而非单一 JSON）；附录 A 追加 `AssistantAskRequest` / `AssistantTurn` / `AssistantFrame`。本轮**不新增 Open question**；流式响应体的类型来源约束已入 `specs/api-type-alignment`，8.2.5（宽 `string` + 前端防御）对 `type` / `role` 同样适用 |
| v1.4 | 2026-12-08 | 按 `add-case-grounded-plan-flow`（与 baseline v11 同步）：5.1 增 plan/draft 与 plan/proposal 的空参 400 分支；5.2 增 `requestPlanDraft` / `requestPlanProposal` / `executePlan` 映射（含半落地文案「已归档旧目标但创建失败，请重试创建」）；9.1 冻结行增至 17 端点 / 16 函数（新增 plan/draft 帧流与 plan/proposal JSON 两行，执行编排 `executePlan` 复用既有 goals 接口、零新写库端点）；附录 A 追加 `PlanDraftRequest` / `PlanProposalRequest` / `PlanProposalResponse` / `ArchiveRef`；重导 `openspec/contracts/openapi.json` 快照。本轮不新增 Open question、不改枚举字典（计划流程无新枚举值） |
| v1.5 | 2026-12-08 | 按 `add-plan-intent-offer`（与 baseline v12 同步）：`AssistantAskRequest` 增可空 `skipPlanIntent`、`AssistantFrame` 增可空 `planOffer`（仅 offer 收尾帧 true）；`askAssistant` 增第四参 skipPlanIntent、返回 `{planOffer}`（函数名不变，9.1 冻结不破坏）；5.1/5.2/8.1/9.1 端点与枚举零新增（offer 非错误分支、无新枚举）；快照重导。意图询问优先于 A1、无钥匙退说法清单 |
