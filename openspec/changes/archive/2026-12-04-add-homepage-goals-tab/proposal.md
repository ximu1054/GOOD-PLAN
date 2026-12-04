# Proposal: add-homepage-goals-tab

## Why

首页第 8 单元（产品方案模块 1「目标体检与最小动作拆解」，P0）。当前目标 tab 仍是 `homepage-shell` 的占位「目标功能即将上线」：用户无法创建、查看或归档目标；今日面板无目标时的「去定个目标」入口（`homepage-today-focus`）点进去只有占位，闭环断开。

依赖核查：`goal` 表字段与主目标选取口径已固化（`openspec/shared-contract-baseline.md` 1.1 / 1.2，C2 已定不修改）。本变更只读写 `goal` 表、复用既有 `GoalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`，不改打卡 / 统计 / 归队 / 提醒四单元的任何契约，**无需修订 4 份既有 spec**。

两项已确认前置决策在本变更落地：

- **D1（只允许 1 个 active 目标）**：创建新目标前必须先归档现有 active 目标。**偏离产品方案第 228 行「同时在追 ≤3 个」**，属用户明确决策，本提案显式记录。
- **D3（体检不引入 Spring AI）**：走内置规则；规则在本提案定死（见 What Changes 第 4 条），可判定、可测试。

## What Changes

1. **目标清单**：`GET /api/home/goals` → `{ activeGoal: GoalResponse | null, archivedGoals: GoalResponse[] }`；`activeGoal` 沿用既有主目标口径（C2，唯一 active），`archivedGoals` 按 `archived_at` 倒序。
2. **C1 定稿（U8 归属）**：DTO 类名 `GoalResponse`（避开已占用的 `GoalView`），字段 `{ id, title, description, miniAction, anchor, status, createdAt, archivedAt }`；`status` 取值定死 `active` / `archived`；可空字段按基线 1.6 标注。
3. **新建目标**：`POST /api/home/goals`（body `{ title, description, miniAction, anchor }`）→ 201 `GoalResponse`；`title` 必填（空白 400、超 255 字符 400）；已存在 active 目标 → **409**；`description` / `miniAction` / `anchor` 空白存 null。
4. **目标体检（内置规则，D3）**：`POST /api/home/goals/checkup`（body 同新建）→ `{ warnings: [{ code, message, suggestion }] }`，只提示不写入、不阻断创建：
   - **R1 `volume_too_large`**：`title` 或 `description` 命中「数字 + 计数类量词」（`个/遍/页/次/组/道/条/杯/公里/kg/斤`）且数字 ≥ 30 → 提示目标量偏大，并按原数量的 1/5（向上取整）给出建议数量；阈值与量词白名单定死（见 design.md 第 6 节）。
   - **R2 `missing_mini_action`**：`miniAction` 为空白 → 提示未设置最小动作、状态不好时没有降级选项。
   - 双命中时 R1 在前、R2 在后。
5. **归档目标**：`PUT /api/home/goals/{id}/archive` → 200 `GoalResponse`；`status=archived`、`archived_at=now`；**不删除任何打卡记录**（无损原则）；目标不存在或已非 active → **409**（仓库无归档先例，沿用既有 check-in 冲突语义，用户确认统一 409）；归档后首页今日 / 统计按「无进行中目标」展示空态，**不新增按归档目标统计**。
6. **目标 tab UI**：进行中目标卡片（名称 / 描述 / 最小动作 / 锚点 / 起始日期 + 两步确认归档）；已归档列表；无进行中目标时展示新建表单；有进行中目标时展示「同时只追 1 个目标，归档后可新建」提示并隐藏表单；体检预警面板提供「按建议调整」与「仍然创建」两个动作。
7. **壳增量**：目标 tab 不再展示占位文案，改为真实面板；进度 tab 由在途 U7 承载（本变更不改其内容），复盘 / 同伴占位、卡片基座、默认今日、品牌栏与底部导航均不变；切到复盘/同伴不发起 `goalsApi` 请求。

**不做**：编辑目标（改名称 / 描述 / 最小动作 / 锚点）、取消归档 / 重新激活、目标模板与推荐、多层子目标拆解树、历史目标迁移导入、Spring AI、图片 / 语音、目标详情页、统计字段扩展、`goal` 表结构变更、`data.sql` 变更。

## Impact

- **specs**：新增能力 `homepage-goals-tab`；修改 `homepage-shell` 的「内容卡片基座」Requirement —— **仅**把占位 Scenario 的 tab 列表收敛为「复盘/同伴」（去掉「目标」，并同步去掉由 U7 承载的「进度」；两种合入顺序结果一致且幂等），Requirement 正文与复盘 / 同伴占位不动（基线 4.1）。`homepage-today-focus` / `homepage-checkin-action` / `homepage-progress-summary` / `homepage-rejoin-banner` / `homepage-nudge-card` 均不修改。
- **backend**：`goal` 包新增 `GoalResponse` / `GoalsResponse` / `GoalCreateRequest` / `GoalCheckupResponse`（含 `GoalWarning`）/ `GoalService` / `GoalController`，`GoalRepository` 增加 1 个派生查询；无表结构变更、无 `data.sql` 变更、既有端点契约不变。
- **frontend**：新增 `src/lib/goalsApi.ts`、`src/components/GoalsTab.tsx` 及测试；`App.tsx` 的目标 tab 渲染 `GoalsTab`，占位分支收窄为复盘/同伴（删除 `labels.goals`；进度仍走 U7 已接线的 `ProgressPage`）；`App.test.tsx` 更新目标 tab 相关断言；`api-schema.d.ts` 重新生成。
- **破坏性变更**：无。目标 tab 从占位变真实功能属预期行为变化。
- **风险 / 注意**：① 体检是启发式规则，存在漏判（如「每天背 100 单词」无计数单位）与边界误判，需在 spec 写明适用范围；② 冒烟会写 `goal` 与 `check_in`（验证归档无损），必须能完整恢复种子态，且**不得写入 `data.sql`**（基线 D4 / 1.8 `spring.sql.init.mode: always`）；③ `App.test.tsx` 现有「目标功能即将上线」断言必须在同一次变更内更新，且目标面板异步取数后断言需改为 `await findBy*`；④ 与 U7 会在 `homepage-shell` 同一 Scenario 上先后修改，归档必须串行（基线 4.1 / 4.3）；⑤ 与 U7 的交叉评审：U7 提案（`add-homepage-progress-tab`）已存在，其 C1–C3 占位需回填为本提案定稿；两者同改 `homepage-shell` 同一 Scenario、同改 `App.tsx` / `App.test.tsx`，必须串行，差异清单见 design.md 第 10 节（基线 2.1 / 4.3）；⑥ 单 active 仅做应用层校验，未加数据库唯一约束（本地单用户 MVP 的已知限制）。
