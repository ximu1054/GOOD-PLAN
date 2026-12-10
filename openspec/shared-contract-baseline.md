# 共享契约基线（涉及「目标」与「统计/进度」的提案前置约束）

> **版本**：v12 · 2026-12-08（以第 6 节修订记录为准）
> **适用**：任何会读写「目标（goal）」或「统计/进度（stats / progress）」的新变更提案（当前预期为 U7 进度 tab、U8 目标 tab）
> **约束力**：**强制**。提案的 `design.md` 必须逐项对照本文件；与本文件冲突的约定不得写入提案。
> **依据**：`openspec/project.md`、`openspec/specs/**`、现有实现代码、`docs/归队-AI目标打卡助手-产品方案.md`

---

## 0. 怎么用这份文档

1. **写提案前先通读全文**，不要只看自己关心的部分。
2. `design.md` 必须包含一节「契约对照」，对第 1、2 节逐项标注：**遵循** / **需修订（附理由）**。
3. 第 1 节是**已固化事实**，只能复用，不得重定义。
4. 第 2 节是**待定契约**，由「归属方」在提案中定死；**另一方只能引用，不得另定**。
5. 发现本文件约定不满足需求 → **回到本文件修订并经用户确认**，不得绕过约定自定格式（依据 AGENTS.md「模块依赖检查」）。
6. 本文件自身变更需经用户确认，修订后提升版本号并追加第 6 节记录。
7. 前后端拆入独立 worktree 并行开发时的协作层契约（命名冻结、契约快照、Mock、合流验收）见平级文档 [parallel-dev-contract.md](parallel-dev-contract.md)；该文档以本文件为上位法，冲突以本文件为准。

---

## 1. 已固化事实（不可重定义）

### 1.1 目标数据模型

`goal` 表字段（`backend/src/main/resources/schema.sql` 第 2–12 行 / `Goal.java` 第 22–36 行）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK AUTO_INCREMENT | 主键 |
| user_id | VARCHAR(64) | 固定 `dev-user` |
| title | VARCHAR(255) | 目标名 |
| description | TEXT | 原始描述 |
| mini_action | VARCHAR(255) | 最小动作，可空 |
| anchor | VARCHAR(255) | 锚点动作，可空 |
| status | VARCHAR(16) | 现有取值 `active`（归档取值待 U8 定义，见 C1） |
| created_at | DATETIME | 创建时间 |
| archived_at | DATETIME | 归档时间，可空 |

与产品方案第 236–246 行的 Goal 模型一致。**新增字段必须走变更提案**，且需评估对既有 4 个单元的影响。

### 1.2 主目标选取口径（4 处共用，改动风险最高）

```java
GoalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
```

- 口径：**dev-user 的 active 目标中创建最早者**
- 调用方：`TodayService`（第 28 行）、`StatsService`（第 36 行）、`RejoinService`、`NudgeService`
- spec 固化位置：`homepage-today-focus`；`homepage-progress-summary` 与 `homepage-rejoin-banner` 均写明「主目标选取沿用 homepage-today-focus 口径」

> ⚠️ 任何改动会同时影响 U2 / U4 / U5 / U6 四个单元。**这四个单元的测试都是 Mockito mock，回归可能测不出来**——改口径必须补充真实集成验证。

### 1.3 统计口径

- 全局约定（`openspec/project.md` 第 32 行）：**完成率 = 已打卡天数 / 应打卡天数，以目标创建日为起点，查询层计算，不存冗余字段**
- 现有实现（`StatsService`）：
  - 第 41 行：起点 = `goal.getCreatedAt().toLocalDate()`
  - 第 42–45 行：当月口径，起点 = `max(目标创建日, 当月 1 日)`
  - 第 51–53 行：`dueDays = between(start, today) + 1`（含两端）、`ratePercent = round(checkedDays * 100 / dueDays)`
- 现有响应（`StatsResponse`）：`{ ratePercent, checkedDays, dueDays, days: [{ date, checkedIn, backfilled }] }`
- 现有端点 `GET /api/home/stats` **无任何查询参数**

### 1.4 打卡记录

`check_in` 表：`id / goal_id / actual_date(DATE) / recorded_at(DATETIME) / is_downgraded / status`

`CheckInRepository` 现有 4 个方法（新增查询前先确认是否可复用）：

```java
Optional<CheckIn> findByGoalIdAndActualDateAndStatus(Long goalId, LocalDate actualDate, String status);
Optional<CheckIn> findByGoalIdAndActualDate(Long goalId, LocalDate actualDate);
List<CheckIn>     findByGoalIdAndActualDateBetweenAndStatus(Long goalId, LocalDate start, LocalDate end, String status);
Optional<CheckIn> findFirstByGoalIdAndStatusOrderByActualDateDesc(Long goalId, String status);
```

补签**不新增字段**：`recorded_at` 的日期晚于 `actual_date` 即为补签（同日打卡不算）。读取方（`StatsService` / `ProgressService` / `RejoinService` / `NudgeService`）一律按 `status=done` 统计，不区分是否补签；只有展示层需要区分（`DayCell.backfilled` / `MonthDay.backfilled`）。

### 1.5 已占用的 OpenAPI schema 名（新 DTO 禁止撞名）

| schema 名 | 定义位置 | 结构 |
| --- | --- | --- |
| `GoalView` | `TodayResponse.GoalView` | `{ title, anchor: string\|null }` |
| `TodayView` | `TodayResponse.TodayView` | `{ checkedIn, downgraded }` |
| `DayCell` | `StatsResponse.DayCell` | `{ date, checkedIn, backfilled }` |
| `NudgeView` | `NudgeResponse.NudgeView` | `{ content, ruleHit }` |
| `BackfillRequest` / `BackfillResponse` | 各自 DTO | `{ date }` / `{ date, backfilled }` |
| `GoalResponse` | `GoalResponse` | `{ id, title, description\|null, miniAction\|null, anchor\|null, status, createdAt, archivedAt\|null }` |
| `GoalsResponse` | `GoalsResponse` | `{ activeGoal: GoalResponse\|null, archivedGoals: GoalResponse[] }` |
| `GoalCreateRequest` | `GoalCreateRequest` | `{ title, description\|null, miniAction\|null, anchor\|null }` |
| `GoalCheckupResponse` / `GoalWarning` | 各自 DTO（`GoalWarning` 为内嵌 record，springdoc 独立入 schemas） | `{ warnings: GoalWarning[] }` / `{ code, message, suggestion }` |
| `ProgressResponse` | `ProgressResponse` | `{ month: MonthHeatmap, trend: WeekPoint[] }` |
| `MonthHeatmap` / `MonthDay` | `ProgressResponse` 内嵌 | `{ month, ratePercent, checkedDays, dueDays, days }` / `{ date, due, checkedIn, backfilled }` |
| `WeekPoint` | `ProgressResponse` 内嵌 | `{ weekStart, ratePercent, checkedDays, dueDays }` |
| `ReviewWeekView` | `ReviewResponse.ReviewWeekView` | `{ weekStart, weekEnd, whatHappened, possibleWhy, tryNext, ruleHit }` |
| `AssistantAskRequest` | `AssistantAskRequest` | `{ message, history: AssistantTurn[]\|null, skipPlanIntent: boolean\|null }`（v12 增 skipPlanIntent） |
| `AssistantTurn` | `AssistantAskRequest.AssistantTurn` | `{ role, text }`（`role` 取 `user` / `assistant`，其他值后端忽略） |
| `AssistantFrame` | `AssistantFrame` | `{ type, text: string\|null, planOffer: boolean\|null }`（`type` 取 `chunk` / `end`；`end` 帧 `text` 为 null；v12 增 planOffer，仅 offer 收尾帧为 true） |
| `PlanDraftRequest` | `PlanDraftRequest` | `{ goalText }`（计划草案请求，v11 新增） |
| `PlanProposalRequest` | `PlanProposalRequest` | `{ goalText, planText }`（计划提案请求，v11 新增） |
| `PlanProposalResponse` | `PlanProposalResponse` | `{ title, description, miniAction\|null, anchor\|null, willArchive: ArchiveRef\|null }`（v11 新增） |
| `ArchiveRef` | `PlanProposalResponse.ArchiveRef` | `{ id, title }`（将被归档的当前 active 目标引用，v11 新增） |
| `WeatherResponse` | `WeatherResponse` | `{ city, condition, temperature }`（高德行政区名 / 实况中文天气 / 整数摄氏度，均非空，v13 新增） |
| `TodayResponse` / `StatsResponse` / `RejoinResponse` / `NudgeResponse` / `NudgeSettingsRequest` / `CheckInRequest` / `ReviewResponse` | 各 DTO | — |

> ❗ springdoc 按类名生成 `components.schemas.<Name>`。**同名不同结构会导致 schema 冲突或相互覆盖**，前端 `api-schema.d.ts` 会直接错乱。新 DTO 命名必须避开上表全部名称。

### 1.6 可空字段与前端类型生成约定

- 对象字段可空：`@Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)`
  → `OpenApiNullabilityConfig` 会自动规范化为 `anyOf[$ref, {type:"null"}]`（该配置**通用遍历 `components.schemas`，不硬编码 DTO 名**，新 DTO 自动适用）
  → 前端生成 `T | null`
- 字段必 present：`requiredMode = REQUIRED`（record 默认不生成 required 列表，不标注会导致字段变可选）
- 前端类型**只能**来自 `npm run gen:api`（拉 `http://localhost:8080/v3/api-docs`），**禁止手写或猜测后端字段**（AGENTS.md 硬规则）
- 后端 DTO 改动必须在**同一次变更**内连带重新生成前端类型并通过前端测试与构建

### 1.7 端点命名惯例

现有 18 个端点，除健康检查外**全部挂在 `/api/home/**`**（与 `api-schema.d.ts` 生成物 paths 逐一对应）：

```
GET  /api/health
GET  /api/home/today
POST /api/home/check-in
POST /api/home/check-in/backfill
GET  /api/home/stats
GET  /api/home/progress
GET  /api/home/rejoin
GET  /api/home/nudge
PUT  /api/home/nudge/dismiss
PUT  /api/home/nudge/settings
GET  /api/home/goals
POST /api/home/goals
PUT  /api/home/goals/{id}/archive
POST /api/home/goals/checkup
GET  /api/home/review
POST /api/home/assistant/reply   ← 流式 `text/event-stream`，分帧推送
POST /api/home/assistant/plan/draft      ← 流式 `text/event-stream`，帧契约与 reply 一致（v11 新增，只读）
POST /api/home/assistant/plan/proposal   ← 普通 JSON（PlanProposalResponse，v11 新增，只读）
GET  /api/home/weather   ← 普通 JSON（WeatherResponse，v13 新增，只读；查询参数 city）
```

> 流式端点共 2 个（reply 与 plan/draft），其余均为普通 JSON 响应体；流式类型来源约束见 `specs/api-type-alignment`。

### 1.8 运行环境事实（影响并行验证）

- `server.port: 8080` **硬编码，无环境变量覆盖**（`application.yml` 第 2 行）→ 换端口只能走命令行 `--server.port=`
- `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` **支持环境变量覆盖**（第 8–10 行）→ 可做数据库隔离
- `spring.sql.init.mode: always`（第 18 行）→ **每次启动都执行 `schema.sql` + `data.sql`**
- `spring.jpa.hibernate.ddl-auto: none`（第 14 行）→ 表结构只由 `schema.sql` 控制
- springdoc 锁定 OpenAPI 3.1（第 22–24 行）
- 后端单测使用随机端口（`Tomcat initialized with port 0`），不占用 8080
- `DASHSCOPE_API_KEY`（助手 RAG 门控，v10 新增）：**仅从环境变量读取**。未配置 → `RagConfig` 的 `@ConditionalOnExpression` 不成立 → `VectorStore`/`RagReplyGenerator` bean 不装配 → 助手回复退回 A1–A6 模板（对前端透明、帧契约不变）。`application.yml` 里 `spring.ai.dashscope.api-key` 落占位默认 `sk-not-configured`（让 DashScope 自动配置能构造 bean、永不出网），**真密钥绝不入库/入 git**；自动化测试恒置空密钥，离线、零 token 成本。向量文件默认落 `backend/data/`（已 gitignore）。v11 补充：案例向量库独立持久化到 `./data/assistant-case-store.json`（`ASSISTANT_CASE_VECTOR_FILE` 可覆盖），与事实库分文件、同一密钥门控；执行复用既有 goals create/archive，**零新写库端点**
- `AMAP_API_KEY`（高德天气门控，v13 新增）：**仅从环境变量读取**（`application.yml` 占位空串）。未配置 → 天气端点 503 且零出网，前端下拉框重现、无错误文案。高德免费档（个人认证）5000 次/日、QPS 3、仅国内城市；行政区划查询 + 天气查询两跳共用配额；Service 内存缓存 10 分钟（手写 JDK Map，无缓存依赖）。自动化测试恒离线（MockRestServiceServer 桩上游）、零配额消耗；日志绝不记完整 URL，异常消息 `key=` 打码
- `BOCHA_API_KEY`（助手经验搜索门控，v14 新增）：**仅从环境变量读取**（`application.yml` 占位空串，经 `bocha.search.key` 绑定）。经验搜索分支受**双钥匙门控**：`DASHSCOPE_API_KEY` 决定经验意图分类器与浓缩能力是否装配（同一 `RagConfig` 门控），`BOCHA_API_KEY` 决定能不能真去搜；**缺任一钥匙或搜索空结果 / 异常 / 浓缩文本未过护栏 → 退回内置经验书架三条固定文案**（不声称搜过网）。博查免费档：注册送 1000 次调用（3 个月有效），超额 0.036 元/次；`POST https://api.bochaai.com/v1/web-search`，`count=5` + `summary=true`，单次一问。自动化测试恒离线（MockRestServiceServer 桩博查 + mock `ChatModel`）、零配额零 token；日志除 `sk-` 打码外增 `Bearer <token>` 打码（密钥走 Authorization 头，异常消息可能回声该头）

### 1.9 日期与时区现状

| 字段 | 类型 | 时区行为 |
| --- | --- | --- |
| `check_in.actual_date` | DATE | 无时区，按日期字面值 |
| `goal.created_at` | DATETIME | 写入与范围查询经同一 JDBC 时区转换 |
| `nudge.triggered_at` | DATETIME | **实测入库为 UTC**（本地 09:02 → 库 01:02） |

### 1.10 展示禁令（任何新图表 / 新文案都必须遵守）

以下约束来自 `openspec/project.md` 第 31 行、产品方案第 302 与 311 行，以及 `homepage-progress-summary` / `homepage-rejoin-banner` / `homepage-nudge-card` 三份已固化 spec：

- **禁止展示任何「连续天数 / streak」类数字**（连续打卡天数、最长连续、断签天数高亮等）
- 漏掉的天显示为**空格**，不得标红、不得用叉号
- 断签**不清空、不归零**
- 文案为事实陈述，不出现鸡汤、催促、羞辱字样
- 趋势图只能表达「**完成率随时间变化**」，**不得**以连续天数作为纵轴

> ❗ U7 要做趋势图时尤其注意：纵轴与指标只能是完成率 / 已打卡天数 / 应打卡天数，不得引入连续天数。

**唯一例外：断签横幅的「已断签 {N} 天」**

- **所属规格**：`openspec/specs/homepage-rejoin-banner/spec.md`（断签横幅展示 Requirement）
- **例外内容**：副文案「已断签 {missedDays} 天 · 随时归队」允许出现漏签天数数字
- **成立条件（四条同时满足，缺一即判违规）**：
  1. 仅作为副文案出现，字号 `text-label-sm`（12px）弱化，不与主文案同级
  2. 不使用任何语义色高亮（无红、无绿、无 warning tint），文字色为 `muted`
  3. 不使用叉号、感叹号图标或「失败 / 连续」等措辞，句式保持「已断签 N 天 · 随时归队」的事实陈述 + 出口
  4. 不得据此派生任何统计、排序或二次指标（如最长断签、断签率）
- **理由**：该数字是归队入口的触发说明，用来解释横幅为何出现；把它彻底藏起来反而让用户不知道发生了什么。除这一处外，1.10 其余条款无例外。

---

## 2. 待定契约（归属方定死，另一方只能引用）

| 编号 | 契约项 | 归属方 | 另一方义务 | 建议默认值（**待确认，非决定**） |
| --- | --- | --- | --- | --- |
| **C1** | 目标 DTO 的类名与字段全集 | **U8** | U7 只能引用，不得自定目标字段 | ✅ **已定（U8：`add-homepage-goals-tab`）**：`GoalResponse { id, title, description, miniAction, anchor, status, createdAt, archivedAt }`；`status ∈ active / archived`；**类名避开 `GoalView`** |
| **C2** | 「主目标」口径 | **U8** | U7 遵循 | ✅ **已定（D1）**：口径**不变**，仍为 1.2 的「dev-user 的 active 目标中创建最早者」；因只允许 1 个 active，实际即唯一 active 目标。**无需修订 4 份既有 spec** |
| **C3** | 应打卡日起点 | **U8** | U7 的统计起点必须与之一致 | ✅ **已定**：沿用 `goal.created_at.toLocalDate()`，**不新增 `startDate` 字段**（YAGNI） |
| **C4** | 统计接口的查询参数风格 | **U7** | U8 若需按目标筛选，走同一套参数风格 | 因 D2 要做趋势图，参数需支持**区间查询**（如 `start` / `end` 或 `months`）。**不需要 `goalId`**（D1 单目标）。命名风格一次定死，不混用路径参数与 query |
| **C5** | 日期类型与跨日边界时区 | **双方确认** | 写入各自 design | 建议：日期语义一律 `LocalDate`；跨日边界按服务端时区；DATETIME 沿用现有 UTC 行为，不在本次变更引入新时区处理 |
| **C6** | 新端点路径 | **双方确认** | 写入各自 design | 建议一律 `/api/home/**`，与现有 8 个端点保持一致 |
| **C7** | 已固化 spec 的 delta 拆分方式 | **双方确认** | 见第 4 节 | 见第 4 节 |

### 2.1 两份提案**同时起草**时的处理规则（重要）

同时起草会与 AGENTS.md「先读被依赖模块 spec」冲突——U8 的契约尚未进入 `openspec/specs/`，U7 无从遵循。因此：

1. **C1–C3 由 U8 提案定稿**。U7 提案中所有涉及目标字段、主目标口径、统计起点的部分，必须写为「**遵循 U8 提案 C1–C3（待定稿）**」，**不得填入自己的假设值**。
2. **C4 由 U7 提案定稿**。U8 若需要按目标筛选，引用 C4，不另定参数风格。
3. 两份 proposal 写完后**必须交叉评审**：逐项核对第 2 节 7 项 + 第 5 节自检清单，把差异列成清单交用户裁决。
4. 交叉评审发现冲突 → **改提案，不改实现**（此阶段尚未写代码，修正成本最低）。
5. 若无法接受「待定稿」占位，**改为串行确认**：U8 提案先写、先确认，U7 提案后写并直接引用 U8 的定稿契约。

---

## 3. 前置决策

### 3.1 已确认（2026-12-04 · 用户决策）

| 编号 | 决策 | 结论 | 连带约束 |
| --- | --- | --- | --- |
| **D1** | 是否允许多个进行中目标？ | **只允许 1 个 active 目标**。创建新目标前必须先归档现有 active 目标 | ① 主目标口径**不变**（1.2），**无需修订** 4 份既有 spec；② 偏离产品方案第 228 行「同时在追 ≤3 个」，属用户明确决策，**提案必须显式说明**；③ U7 **不需要**「切换目标」能力 |
| **D2** | U7 是否做趋势 / 多维统计？ | **要做热力图 + 趋势图** | ① 属**扩 scope**（产品方案第 303 行将趋势折线/多维统计列为模块③ Out of Scope、属 P1），提案必须说明这是用户明确决策；② **严禁任何「连续天数 / streak」类指标**，见 1.10；③ 需定 C4 区间参数风格；④ 与将来 P1「周度归因复盘」可能重叠，提案需划清边界 |
| **D3** | 目标体检是否引入 Spring AI？ | **不引入**，走内置规则 / 模板（与 U6 降级态一致） | ① 不新增 AI 依赖；② 体检规则需在 U8 提案中定死（可判定、可测试）；③ 无需 ADR |

> **D3 范围澄清（2026-12-08 · v10）**：D3 的「不引入 Spring AI」仅约束**目标体检**（`goals/checkup` 仍走内置规则 / 模板、不引入 AI，D3 就该范围**仍成立**）。变更 `add-assistant-rag-knowledge-base` 就**助手回复生成**范围引入 Spring AI（Spring AI Alibaba / 百炼·通义千问 `qwen-plus` + `text-embedding-v3` + 本地文件 `SimpleVectorStore`），带完整失败降级（无密钥 / 出网异常 / 护栏拦截 / 无目标 → 退回 A1–A6 模板），决策见 `docs/adr/0004-引入Spring-AI与RAG知识库.md`。即 **D3 就助手范围被推翻、就目标体检范围仍成立**；原「无需 ADR」相应更正为「助手范围见 ADR-0004」。

### 3.2 仍待确认

| 编号 | 决策 | 影响面 |
| --- | --- | --- |
| **D4** | 「先做一些模拟数据」的具体方式 | ① 若插入本地库历史打卡 → 必须能完整恢复种子态，且**不得写入 `data.sql`**（`spring.sql.init.mode: always` 会让每次启动都插入，永久污染种子态）；② 若前端写死假数据 → **违反**「前端类型必须由后端生成、禁止手写猜测字段」硬规则；③ 若作为 U7 提案的一个任务 → 需在 `tasks.md` 写明构造与恢复步骤 |

---

## 4. 已固化 spec 的修改约定

### 4.1 `homepage-shell`（占位要求）——U7 与 U8 都会碰

现状：第 81–89 行「内容卡片基座」的 Scenario 明确要求「切换到进度/目标/复盘/同伴 tab → 占位文案保持『××功能即将上线』不变」。

约定：

- 各自 delta **只修改自己 tab** 相关的 Scenario 描述（U7 改进度、U8 改目标）
- 「内容卡片基座」的 Requirement 正文（`rounded-3xl` + `bg-card` + `border`）**两边都不得删改**
- 复盘 / 同伴的占位要求（第 35–43 行）**任何一方都不得改动**
- 两份 delta 若对同一条 Requirement 的改法冲突 → **停下来找用户确认**，不得各自归档

### 4.2 主目标口径变更时的连带修订清单

若 C2 决定改动 1.2 的口径，**必须同步修订**：

1. `openspec/specs/homepage-today-focus/spec.md`（口径定义处）
2. `openspec/specs/homepage-progress-summary/spec.md`（写明沿用 today-focus）
3. `openspec/specs/homepage-rejoin-banner/spec.md`（写明沿用 today-focus）
4. `openspec/specs/homepage-nudge-card/spec.md`（实现依赖该查询）

### 4.3 归档约束

- 先合入 `openspec/specs/`、后移动变更目录，顺序不可颠倒
- `openspec/changes/archive/` **只读**（其 README 第 11 行）→ 已归档的 delta 无法再改
- 两份变更若修改同一份 spec，**必须串行归档**；后归档方需先读已合入的 spec 再写 delta
- **冲突必须在归档前解决**，不要推迟到归档阶段

---

## 5. 提案自检清单（`design.md` 必须逐项回答）

- [ ] 是否**复用**而非重定义了第 1 节的已固化事实？
- [ ] 新 DTO 类名是否避开了 1.5 的全部已占用名称？
- [ ] 可空字段是否按 1.6 的 `@Schema(nullable = true, requiredMode = REQUIRED)` 写法标注？
- [ ] 第 2 节待定契约：属于**本方归属**的是否已定死？属于**对方归属**的是否只引用、未另定？
- [ ] 是否改动了主目标口径？若是，是否列出了 4.2 的 4 份连带修订 spec？
- [ ] 是否改动了已固化 spec？若是，delta 是否只动自己范围内的 Scenario（4.1）？
- [ ] 新端点路径是否符合 1.7 的 `/api/home/**` 惯例？
- [ ] 日期类型与跨日边界处理是否符合 1.9 与 C5？
- [ ] 是否声明前端类型由 `npm run gen:api` 生成、且不手写后端字段？
- [ ] 是否已与另一份在途提案完成交叉评审，并列出差异清单？

---

## 6. 修订记录

| 版本 | 日期 | 变更 |
| --- | --- | --- |
| v1 | 2026-12-04 | 初版：基于 U1–U6 已固化契约、现有实现与产品方案整理；含 7 项待定契约、3 项前置决策 |
| v2 | 2026-12-04 | 固化用户决策 D1（单 active 目标）/ D2（要做热力图 + 趋势图）/ D3（不引入 Spring AI）；据此定死 C2、C3 并收窄 C1、C4；新增 1.10 展示禁令（禁 streak 类指标）；新增 D4（模拟数据方式）待确认 |
| v3 | 2026-12-04 | 按 U8 提案（`add-homepage-goals-tab`）定稿 C1：`GoalResponse` 字段全集与 `status` 取值（`active` / `archived`）；其余章节不变 |
| v4 | 2026-12-04 | 1.10 展示禁令增「已断签 {N} 天」唯一例外条款（限 `homepage-rejoin-banner`，须 12px 弱化、不用语义色、不派生出任何统计）；依据 `unify-block-states-and-terms` 变更 T6.1 |
| v5 | 2026-12-04 | 按 `add-checkin-backfill` 提案：1.4 补「补签不新增字段」判定口径（`recorded_at` 日期晚于 `actual_date`）；连带把 1.3 响应形状、1.5 已占用 schema 名（新增 `BackfillRequest` / `BackfillResponse`、`DayCell` 加 `backfilled`）、1.7 端点清单改为与实现一致 |
| v6 | 2026-12-05 | 新增平级文档 `parallel-dev-contract.md`（跨 worktree 并行开发协作层：命名冻结、数据格式、分页、信封、错误码、幂等、四态字典、枚举、函数名对齐、Mock、联调流程）；本文件仍为上位法，第 0 节补用法指引 |
| v7 | 2026-12-05 | 按 `add-weekly-review-card` 归档：1.5 已占用 schema 名增 `ReviewResponse` / `ReviewWeekView`；1.7 端点清单增 `GET /api/home/review`；规则能力规格见 `specs/weekly-review`（R3「断在固定日子」经用户 2026-12-05 拍板删除，实际五条规则） |
| v8 | 2026-12-05 | 合流时一并补齐 1.5 历史欠账（用户确认）：增录 `GoalResponse` / `GoalsResponse` / `GoalCreateRequest` / `GoalCheckupResponse` / `GoalWarning` / `ProgressResponse` / `MonthHeatmap` / `MonthDay` / `WeekPoint` 九个已占用名（含结构，其 中 `GoalWarning` 为后端 worktree v7 起草补录、并表时折进本条）；1.7 端点清单同步为与生成物一致的 14 个（此前漏记 goals 组 4 个 + progress） |
| v9 | 2026-12-07 | 按 `add-ai-planning-chat` 归档：1.5 增 `AssistantAskRequest` / `AssistantTurn` / `AssistantFrame` 三个已占用名（含结构）；1.7 端点清单增至 15 个，新端点 `POST /api/home/assistant/reply` 标注为流式 `text/event-stream`（全库唯一非普通 JSON 响应体，其类型来源约束见 `specs/api-type-alignment`「非普通响应体（流式）的类型来源」）。本轮**不新增待定契约**、**不改 1.10 展示禁令**（无新例外：助手文案同样受禁 streak / 「漏」类表述约束）；1.6 可空写法与生成物链路沿用不变 |
| v10 | 2026-12-08 | 按 `add-assistant-rag-knowledge-base`：3.1 增 **D3 范围澄清**（Spring AI 就**助手回复生成**引入、就**目标体检**仍不引入，见 ADR-0004）；1.8 补运行环境事实 `DASHSCOPE_API_KEY`（RAG 门控：无密钥 → bean 不装配 → 助手走 A1–A6 模板；测试恒无密钥、离线零 token）。**契约零变化**：不新增 schema（T10 实测 26/26 无 diff）、不新增端点（15/15）、1.5/1.7 不动；助手输出仍受 1.10 展示禁令约束（`ForbiddenOutputGuard` 与措辞审计共用同一禁词常量、无新例外）；前端类型 `gen:api` 哈希不变（T11） |
| v11 | 2026-12-08 | 按 `add-case-grounded-plan-flow`：1.5 增 `PlanDraftRequest` / `PlanProposalRequest` / `PlanProposalResponse` / `ArchiveRef` 四个已占用名（含结构，可空字段按 1.6 写法）；1.7 端点清单增至 17 个，新增 `POST /api/home/assistant/plan/draft`（流式，帧契约与 reply 一致）与 `POST /api/home/assistant/plan/proposal`（普通 JSON），两者均只读；1.8 补案例向量库独立持久化事实。执行复用既有 goals create/archive，零新写库端点；单目标约束（D1）与断签无损不变；计划输出仍受 1.10 展示禁令约束（无新例外）；前端类型已重新生成（新 4 schema + 2 path） |
| v12 | 2026-12-08 | 按 `add-plan-intent-offer`：1.5 更新 `AssistantAskRequest`（增可空 `skipPlanIntent`）与 `AssistantFrame`（增可空 `planOffer`，仅 offer 收尾帧为 true）两结构行；**零新端点、零新 schema 名**（1.7 仍 17 个）；帧顺序契约不变；意图询问优先于 A1、无钥匙退说法清单；前端类型已重新生成、快照重导。加性可空字段，无对外破坏 |
| v13 | 2026-12-09 | 按 `add-weather-badge` 归档：1.5 增 `WeatherResponse`；1.7 端点清单增至 18 个，新端点 `GET /api/home/weather`（普通 JSON、只读、查询参数 city）；1.8 补 `AMAP_API_KEY` 门控与高德免费档事实。前端类型已重新生成（新 1 schema + 1 path）、快照重导；展示禁令不变（天气文案过 `ForbiddenOutputGuard` 禁词单一来源检查）；壳品牌栏规格增天气段（自取数、失败下拉框重现、窄视口不折行） |
| v14 | 2026-12-09 | 按 `add-assistant-experience-search` 归档：**契约零变化**——零新端点、零新 schema（1.5/1.7 不动，实测 api-docs 与已提交快照逐字节相同、`gen:api` 产物 diff 为空）、帧契约不变、前端零代码改动（277/277 测试与 build 全绿）。1.8 补 `BOCHA_API_KEY` 门控与博查免费档事实（双钥匙门控：缺任一钥匙 / 搜索空 / 异常 / 护栏拦截 → 退内置经验书架，不声称搜过网）。能力增量见 `specs/ai-planning-chat` 新四条 Requirement（经验意图识别与优先级 / 搜索接地的经验回复 / 内置经验书架备胎 / 经验分支日志脱敏）；优先级不变量：计划意图 > 经验意图 > A1 短路。1.10 展示禁令无新例外（书架文案与模型浓缩文本均过同一禁词常量）；浓缩字数上限经用户 2026-12-09 验收拍板定为 **200 字**（原提案 120 字，真机实测模型常超）；日志脱敏在 `sk-` 之外增 `Bearer <token>` 打码 |
| v15 | 2026-12-10 | 按 `fix-assistant-thread-autoscroll` 归档（纯前端可见性修复）：**契约零变化**——零新端点、零新 schema（1.5/1.7/1.8 均不动，实测 api-docs 与快照逐字节相同、`gen:api` 产物 diff 为空），后端零改动（347 条基线不变）。能力增量以**加 Scenario** 方式合入：`homepage-shell` +2（桌面视口长对话不遮挡、助手面板最后一张卡不被 dock 遮挡，共 18 个 Scenario）、`ai-planning-chat` +2（逐字上屏期间持续跟随到底、上翻不硬拉回且发新提问恢复跟随）；两份 delta 实测均为只增不改（+13/-0 与 +12/-0），既有 Requirement 与 Scenario 正文一字未改。1.10 展示禁令无新例外（未新增任何文案）。**窄视口（≤480px）本轮未实测**（本地无可用视口工具，用户 2026-12-10 拍板采用保守口径）：新 Scenario 只约束桌面视口，窄视口的同一要求仍由既有条目「移动视口下入口不挤压」承担，未升级也未声称已验。
| v16 | 2026-12-10 | 按 `fix-backend-test-env-coupling` 归档（纯测试基建修复，零业务代码改动）：**契约零变化**——零新端点、零新 schema、1.5 / 1.7 / 1.8 均不动（接口与 DTO 一行未改，前端类型生成物无需重生成）；1.10 展示禁令无新例外。用例总数 347 前后不变（新增的是一条集中断言，写在既有方法内）。新增能力 `specs/backend-test-hermeticity`（2 条 Requirement / 9 个 Scenario）：测试结果不受厂商密钥环境变量影响、无钥匙分支必须在测试自身声明。修复前本机带真钥匙时全量跑 `Tests run: 347, Failures: 4`（其中 1 条断言读到了开发库真实目标文案、3 条门控用例被环境翻转），修复后带钥匙与不带钥匙两跑均 347/0/0、分项计数逐类一致，全上下文启动数 7→6。**遗留事实**（不属本能力范围）：9 个全上下文类仍连开发库 `kuajing`，`backend.md §6`「不依赖真实数据库」对其为已违反状态；用户 2026-12-10 定下口径：普通测试不连库，取数测试可例外、允许碰业务库（须事务回滚 + 不改动既有业务行），由后续变更 `add-repository-layer-tests` 落地。
| v17 | 2026-12-10 | 按 `add-repository-layer-tests` 归档（纯测试补强，零业务代码改动）：**契约零变化**——零新端点、零新 schema、1.5 / 1.7 / 1.8 均不动（`src/main` 零 diff 以哈希快照举证，接口与 DTO 不可能变，前端类型生成物无需重生成）；1.10 展示禁令无新例外。新增能力 `specs/backend-repository-semantics`（2 条 Requirement / 10 个具名 Scenario）：仓储层 7 个自定义查询方法全部有真库语义用例、实体与库表映射在测试期受校验（生产 `ddl-auto` 仍为 `none`）；`specs/backend-test-hermeticity` 只增一条交叉引用 Scenario「取数语义测试是受边界约束的例外」。用例总数 347 → **359**（新增 12 条：Goal 3 / CheckIn 6 / Nudge 3），全上下文启动数 6 → 7；带真钥匙与子进程清钥匙两跑均 359/0/0。**遗留事实（四项，均未解决，已另立变更）**：① 提醒当天去重窗口因 `DATETIME(0)` 舍入失效（高）→ `fix-datetime-day-rollover`；② `check_in` 缺 `(goal_id, actual_date)` 唯一约束、打卡主路径可 500（中，趁表 0 行加）→ `fix-checkin-same-day-uniqueness`；③ 时区往返仅时区路径已排除、舍入路径未覆盖；④ `goal.created_at` 跳日舍入可让当天打卡从热力图与已打卡天数里消失（中高，与①同源同修法）。另：三条查数据次生约束已写入 `.qoder/rules/database.md §7`（绕过 JPA 直读必须显式 `CONVERT_TZ`；同一列两种读法相差 8 小时；无小数秒 `DATETIME` 是四舍五入而非截断）。
