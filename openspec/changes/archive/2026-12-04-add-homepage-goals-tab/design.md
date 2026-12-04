# Design: add-homepage-goals-tab

## 方案总述

复用 `goal` 表与既有主目标口径（C2 不变），新增 4 个 `/api/home/goals**` 端点（清单 / 新建 / 归档 / 体检）；体检为纯函数式内置规则，不引入 Spring AI；无表结构变更、无 `data.sql` 变更。前端目标 tab 直接消费 `npm run gen:api` 生成的类型。

## 1. 契约对照（基线强制）

### 1.1 对基线第 1 节（已固化事实）

| 条目 | 结论 | 说明 |
| --- | --- | --- |
| 1.1 目标数据模型 | **遵循** | 不新增 / 不修改 `goal` 字段；本变更只读写既有字段。`status` 取值 `active` / `archived` 属 C1 定义范围。 |
| 1.2 主目标选取口径 | **遵循** | 复用 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`；C2 已定不修改，4 份既有 spec 不动。 |
| 1.3 统计口径 | **遵循** | 本变更不涉及统计端点与完成率计算。 |
| 1.4 打卡记录 | **遵循** | 归档只改 `goal.status` / `archived_at`，不删除、不清空、不改写 `check_in`。不新增 `CheckInRepository` 方法。 |
| 1.5 已占用 schema 名 | **遵循** | 新名称 `GoalResponse` / `GoalsResponse` / `GoalCreateRequest` / `GoalCheckupResponse` / `GoalWarning` 均不与 `GoalView` / `TodayView` / `DayCell` / `NudgeView` 及现有 Response 撞名。 |
| 1.6 可空字段约定 | **遵循** | 可空字段 `@Schema(nullable = true, requiredMode = REQUIRED)`；`activeGoal` 为 `$ref` 可空，由 `OpenApiNullabilityConfig` 规范化为 `anyOf[$ref, null]`；前端类型只来自 `gen:api`。 |
| 1.7 端点命名惯例 | **遵循** | 4 个新端点均在 `/api/home/**` 下。 |
| 1.8 运行环境事实 | **遵循** | 不改端口 / 数据源 / 初始化配置；无新表，`spring.sql.init.mode: always` 不受影响。 |
| 1.9 日期与时区 | **遵循** | `createdAt` / `archivedAt` 沿用 `LocalDateTime`，不引入新时区处理；前端只按字符串截取日期部分展示（避免 `Date` 解析偏移）。 |
| 1.10 展示禁令 | **遵循** | 不展示任何 streak / 连续天数；归档案与空态文案为事实陈述，无鸡汤 / 催促 / 羞辱。 |

### 1.2 对基线第 2 节（待定契约）

| 编号 | 归属 | 本提案处理 |
| --- | --- | --- |
| **C1** | **U8** | **定稿**：`GoalResponse { id, title, description, miniAction, anchor, status, createdAt, archivedAt }`；`status` ∈ `active` / `archived`。与基线建议一致，无偏离。 |
| **C2** | U8 | **遵循已定结论**：口径不变；`activeGoal` 沿用 1.2。 |
| **C3** | U8 | **遵循已定结论**：不新增 `startDate`；本变更不计算应打卡日。 |
| **C4** | U7 | **不引用、不另定**：本变更无统计查询参数；单 active 不需要 `goalId` 过滤。 |
| **C5** | 双方 | **遵循**：日期语义沿用；无新时区处理。 |
| **C6** | 双方 | **遵循**：`/api/home/goals**`。 |
| **C7** | 双方 | **按第 7 节拆分**：新增 `homepage-goals-tab` 全量 spec；`homepage-shell` 仅改「内容卡片基座」的占位 Scenario；与 U7 串行归档。 |

## 2. C1 定稿：DTO 与 OpenAPI 契约

```java
// goal/GoalCreateRequest.java —— 新建与体检共用（同一表单载荷，语义相同）
public record GoalCreateRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String description,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String miniAction,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String anchor) {
}

// goal/GoalResponse.java
public record GoalResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String description,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String miniAction,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String anchor,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDateTime createdAt,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDateTime archivedAt) {
}

// goal/GoalsResponse.java
public record GoalsResponse(
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) GoalResponse activeGoal,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<GoalResponse> archivedGoals) {
}

// goal/GoalCheckupResponse.java
public record GoalCheckupResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<GoalWarning> warnings) {

    public record GoalWarning(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String message,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String suggestion) {
    }
}
```

- `GoalResponse.description` 纳入契约（用户确认的表单字段含描述，进行中卡片消费该字段）。
- 请求 DTO 的可空字段同样标注 nullable，保证前端生成 `string | null`，不逼前端臆造空串。
- 不暴露实体 `Goal`；`userId` 固定 `dev-user` 不进入 DTO。

## 3. 后端设计

### 3.1 Repository（仅 1 个新派生查询）

```java
List<Goal> findByUserIdAndStatusOrderByArchivedAtDesc(String userId, String status);
```

主目标查询继续复用既有 `findFirstByUserIdAndStatusOrderByCreatedAtAsc`，不新增第二个"取 active"的方法。

### 3.2 GoalService

| 方法 | 行为 |
| --- | --- |
| `GoalsResponse list()` | `activeGoal` = 既有主目标查询结果（无则 null）；`archivedGoals` = 新派生查询（`status=archived`，`archivedAt` 倒序）逐个映射。 |
| `GoalResponse create(GoalCreateRequest req)` | ① `title` trim 后为空 → 400；`title` / `miniAction` / `anchor` **trim 后长度**超 255 字符 → 400；② 已存在 active → 409；③ 写入 `userId=dev-user`、`status=active`、`createdAt=now`、`archivedAt=null`，`description` / `miniAction` / `anchor` trim 后空白一律存 null；④ 返回 `GoalResponse`。 |
| `GoalResponse archive(Long id)` | ① 目标不存在或 `status != active` → 409（沿用既有 `POST /api/home/check-in` 无目标 409 的冲突语义；仓库无归档先例，用户确认统一 409）；② 置 `status=archived`、`archivedAt=now` 后保存；③ **不触碰 `check_in`**；④ 返回 `GoalResponse`。 |
| `GoalCheckupResponse checkup(GoalCreateRequest req)` | 纯规则计算，不读库、不写库、不校验 title（干跑）；按 R1 → R2 顺序返回 warnings（可为空列表）。 |

校验失败用 `ResponseStatusException`（400 / 409），不新增错误 DTO；前端按状态码映射固定文案。

**已知限制**：单 active 只做应用层「先查后写」校验，不加数据库唯一约束——本地单用户 MVP 不存在并发创建场景（YAGNI）；若将来引入并发或多实例，需回到提案补强一致性方案。

### 3.3 GoalController

| 端点 | 返回 |
| --- | --- |
| `GET /api/home/goals` | 200 `GoalsResponse` |
| `POST /api/home/goals` | 201 `GoalResponse`（`@ResponseStatus(CREATED)`） |
| `PUT /api/home/goals/{id}/archive` | 200 `GoalResponse` |
| `POST /api/home/goals/checkup` | 200 `GoalCheckupResponse` |

路径风格与既有 `PUT /api/home/nudge/dismiss` 的状态变更惯例一致；不引入路径参数与 query 混用。

## 4. 前端设计

### 4.1 goalsApi.ts

```ts
export type GoalData = components['schemas']['GoalResponse']
export type GoalsData = components['schemas']['GoalsResponse']
export type GoalPayload = components['schemas']['GoalCreateRequest']
export type GoalCheckupData = components['schemas']['GoalCheckupResponse']

getGoals(): Promise<GoalsData>                    // 非 2xx / 网络异常 → 抛「加载失败，请稍后重试」
checkupGoal(payload: GoalPayload): Promise<GoalCheckupData> // 非 2xx / 网络异常 → 抛「提交失败，请重试」
createGoal(payload: GoalPayload): Promise<GoalData>   // 409 → 「已有进行中目标，请先归档」；其他非 2xx / 网络异常 → 「提交失败，请重试」
archiveGoal(id: number): Promise<GoalData>            // 非 2xx / 网络异常 → 「归档失败，请重试」
```

错误文案统一由 `goalsApi` 按动作 + 状态码映射为固定 `Error.message`，组件直接展示该文案，不再各自判断状态码；这样 409 专属提示与通用失败提示不会冲突。

fetch 模式与 `todayApi` / `progressApi` / `rejoinApi` 一致；类型全部来自 `api-schema.d.ts`，**不手写后端字段**。

### 4.2 GoalsTab.tsx

**取数状态**：挂载时 `getGoals()`；`null && !failed` → 「加载中…」；失败 → 「加载失败，请稍后重试」（不白屏）。

**布局（自上而下）**：

1. **进行中目标卡片**（`activeGoal != null`）：`rounded-3xl + bg-card + border` + 既有柔和阴影 `shadow-[0_8px_24px_rgb(58_46_38/0.05)]`（壳基座）；标签「当前目标」12px 弱化 → 目标名 20px/600 → 描述（非空时 12px 弱化、两行截断）→ 「最小动作：{miniAction}」14px → 锚点 chip（12px 暖橙字 + 橙 10% 底，样式与今日焦点一致）→ 「自 {M月D日} 起」12px → 归档入口。
   - 归档为**两步确认**：点「归档目标」→ 卡片内出现「归档后历史打卡保留。确认归档？」+「确认归档」/「取消」；确认调 `archiveGoal`，成功后 `getGoals()` 刷新；失败展示「归档失败，请重试」，**当前目标卡片保持展示**，不重新拉取、不本地移除。
   - 卡片底部提示「同时只追 1 个目标，归档后可新建」12px 弱化（D1 的可见解释）。
2. **新建表单**（`activeGoal == null`）：标题「新建目标」16px/600；字段：目标名（必填）、描述（选填 textarea）、最小动作（选填）、锚点（选填）；主按钮「创建目标」。`title.trim()` 为空时不发请求，展示「请填写目标名」。提交时**四个字段全部出现在 body 中**（空值用空串，不省略 key——基线 1.6 要求字段必 present），后端 trim 后空白转 null。
3. **已归档列表**（`archivedGoals.length > 0`）：「已归档」12px 弱化标题 + 列表项（目标名 14px/600 + 「已归档 · {M月D日}」12px 弱化）；按接口顺序展示，前端不重排；为空不渲染该区块。

**体检两段式交互**：

- 点「创建目标」→ 先 `checkupGoal(payload)`。
- 无 warnings → 直接 `createGoal`。
- 有 warnings → 不创建，在表单内展示预警面板：每条 `message`（14px）+ `suggestion`（12px 弱化）；动作：「按建议调整」（ghost，清空预警回到表单）与「仍然创建」（调 `createGoal`）。
- 任一字段变化即清空预警、按钮恢复「创建目标」（避免对旧输入重复告警）。
- 提交中按钮禁用并显示「提交中…」；创建失败（非 409）显示「提交失败，请重试」并保留表单内容；409 显示「已有进行中目标，请先归档」并保留表单内容（错误文案直接使用 `goalsApi` 抛出的固定 message）。
- 表单控件用原生 `input` / `textarea` + 既有 token 样式，不引入新的 UI 依赖（shadcn/ui 按需引入原则）。

**日期展示**：`formatMonthDay(iso)` 取 `iso.slice(0, 10)` 后按 `-` 拆分，输出 `M月D日`，不经 `Date` 解析，规避基线 1.9 的时区偏移。

**视觉约束**：只用既有 token（`bg-card` / `border-border` / `text-primary` / `bg-accent` / `text-muted-foreground` / `text-destructive`）与 5 级字阶中的 20 / 16 / 14 / 12；不出现 streak / 连续天数。

**长文本**：目标名 / 锚点 / 已归档目标名使用 `break-words`，描述用两行截断；≤480px 不产生横向滚动。

### 4.3 App.tsx 接线

- `tab === 'goals'` → `<GoalsTab />`；`progress` 渲染 U7 已落地的 `ProgressPage`（U7 前端已先行接线）；占位分支只剩 `review` / `buddy`。
- **壳其余行为零改动**：默认 tab 仍为 `today`；品牌栏、底部导航、`main` 滚动容器与 `pb-20` 保持不变（homepage-shell「默认展示今日 / 品牌栏 / 图标导航 / 移动端优先布局」）；复盘/同伴仍为纯占位，不渲染 `GoalsTab`、不调用 `goalsApi`。
- **占位文案退役**：`labels` 收窄为 `Record<'review' | 'buddy', string>` 并删除 `goals` 键，避免目标 tab 残留「目标功能即将上线」死配置；占位分支因此只可能渲染复盘/同伴（shell spec「内容卡片基座 · 查看占位面板」）。
- **壳不取数**：App 只按 tab 渲染，取数与变更刷新全部在 `GoalsTab` 内完成，不向壳传数据（homepage-shell Purpose）。
- 目标 tab 的卡片沿用壳基座与内容区底部留白（`main` 的 `pb-20`），组件自身不加滚动容器。
- **跨 tab 一致性复用现有机制**：今日面板在切到目标 tab 时卸载、切回时重新挂载并各自 `getToday` / `getStats` / `getRejoin` 取数，因此归档 / 新建后无需新增 refreshKey 计数器（YAGNI）。
- `App.test.tsx` 需 mock `@/lib/goalsApi`（beforeEach 给 `getGoals` 一个默认成功值，避免未设置 mock 的用例因 `undefined` 崩溃），把「目标功能即将上线」断言改为真实面板断言（新建表单或当前目标卡片）；目标 tab 下补品牌栏、底部导航与目标选中态断言；从今日切到复盘/同伴时断言 `getGoals` **未被调用**。

## 5. 关键取舍

| 取舍点 | 选择 | 理由 |
| --- | --- | --- |
| 体检方式 | 独立 `POST /checkup` 干跑 | 需要"先预警、用户选择后再创建"；若创建后才预警，回滚写入代价高且违反"预警在创建前"的产品语义。 |
| 体检位置 | 后端内置规则 | 规则是业务判定，需 Java 单测覆盖边界；前端只展示生成契约，不复制规则。 |
| 元数据端点数量 | 4 个显式端点 | 资源语义清晰、各自可测；不合并为带 `dryRun` 的万能端点（可读性差且契约含糊）。 |
| 归档判定 | 非 active → 409 | 仓库唯一的状态冲突先例是 `POST /api/home/check-in` 无目标 409；归档无历史约定，用户确认统一用 409（不用 404），前端统一提示「归档失败，请重试」。 |
| 创建冲突 | 409 | 与既有 `POST /api/home/check-in` 无目标返回 409 的语义一致。 |
| 归档确认 | 卡内两步确认 | 可测试、无浏览器弹窗依赖；比 `window.confirm` 更符合移动端卡片交互。 |
| 列表刷新 | 每次变更后重新 `GET` | 单一数据源，避免本地拼接与后端排序（archivedAt 倒序）不一致。 |
| 编辑 / 取消归档 | 不做 | 不在用户确认的 U8 范围内，YAGNI；后续变更再引入。 |
| `description` | 纳入表单与契约 | 用户确认的 U8 范围含描述字段；进行中卡片消费该字段，不是预留。 |

## 6. 体检规则（定死）

输入：`title`、`description`、`miniAction`（均先 trim）。

| 规则 | code | 判定 | message | suggestion |
| --- | --- | --- | --- | --- |
| R1 数量过大 | `volume_too_large` | 在 `title` + `description` 中匹配正则 `(\d+)\s*(个|遍|页|次|组|道|条|杯|公里|kg|斤)`，取最大数字 `n` 及其所在匹配的单位 `unit`；`n >= 30` 命中 | 「目标量偏大（{n}{unit}），更难持续」 | 「建议先降到约 {ceil(n/5)}{unit}（原目标的 1/5），或只保留 15 秒能干完的版本」 |
| R2 缺少最小动作 | `missing_mini_action` | `miniAction` 为 null 或空白 | 「还没设置最小动作，状态不好时只能硬撑或放弃」 | 「填一个 15 秒内能完成的动作，状态不好时用它降级」 |

- 阈值常量 `VOLUME_THRESHOLD = 30`，量词白名单如上定死。
- 边界：`29 个` 不触发、`30 个` 触发、`30 分钟` **不触发**（分钟不在白名单）、`100 个` 出现在描述也触发。
- 已知漏判：「每天背 100 单词」无计数单位不触发——属启发式规则的可接受边界，写入 spec。
- 双命中顺序固定 R1 → R2。

## 7. spec delta 拆分与归档约束

1. **新增** `specs/homepage-goals-tab/spec.md`：本变更全部能力。
2. **修改** `specs/homepage-shell/spec.md`「内容卡片基座」Requirement：仅把 Scenario「查看占位面板」的 WHEN 从「进度/目标/复盘/同伴」改为「复盘/同伴」（进度由 U7「add-homepage-progress-tab」承载，目标由本变更承载）；Requirement 正文（`rounded-3xl` + `bg-card` + `border`）、「移动视口无遮挡」Scenario、复盘/同伴占位 Requirement **一字不动**（基线 4.1）。目标面板不属于占位面板，其卡片视觉由 `homepage-goals-tab` 自行约束，内容区底部留白沿用壳的 `pb-20`。合入顺序无关：若 U7 先合入（WHEN 为「目标/复盘/同伴」），本增量再合入后收敛为「复盘/同伴」；若本增量先合入，U7 后续合入同一文本，结果一致且幂等。
3. **不修改**：`homepage-today-focus`（「去定个目标」已定义切 tab，落点变为真实表单属增量能力，不改契约）、`homepage-checkin-action`、`homepage-progress-summary`、`homepage-rejoin-banner`、`homepage-nudge-card`。
4. **与 U7 的串行约束**：U7 提案（`add-homepage-progress-tab`）已起草，其 C1–C3 处为「待 U8 定稿」占位。U8 先归档后，U7 须以 U8 已合入的 shell 文本为基线再把「进度」去掉（最终 WHEN 只剩复盘/同伴）；若两者都未归档，不得任意一方先归档完成而另一方仍基于旧文本。若 U7 代码先行落地（当前工作区即如此），本增量的 WHEN 同样直接写「复盘/同伴」，两种顺序结果一致。

## 8. 第 5 节自检清单逐项回答

- [x] **复用而非重定义第 1 节事实**：goal 字段、主目标口径、打卡无损、日期与时区全部复用（1.1 表）。
- [x] **新 DTO 避开 1.5 已占用名称**：5 个新名称均唯一，`GoalResponse` 明确避开 `GoalView`。
- [x] **可空字段按 1.6 标注**：`description` / `miniAction` / `anchor` / `archivedAt` / `activeGoal` 全部 `nullable = true, requiredMode = REQUIRED`。
- [x] **C1 定死、C4 只不另定**：C1 字段与 status 取值定稿；C2 / C3 遵循；C4 属 U7，未定义任何统计参数。
- [x] **是否改主目标口径**：否；无 4.2 连带修订。
- [x] **是否改已固化 spec**：只改 `homepage-shell` 占位 Scenario 的 tab 列表，正文与复盘/同伴不动（第 7 节）。
- [x] **新端点符合 1.7**：全部 `/api/home/goals**`。
- [x] **日期与跨日边界符合 1.9 / C5**：沿用 `LocalDateTime`，无新时区处理；展示按字符串截取。
- [x] **前端类型由 `gen:api` 生成**：`goalsApi.ts` 只做 `components['schemas'][*]` 别名，无手写字段；任务含重新生成与构建。
- [x] **交叉评审**：U7 提案（`add-homepage-progress-tab`）已存在，已逐项核对 C1–C3、shell delta、App/测试与 DRY 提炼范围，差异清单见第 10 节；无实质契约冲突，但 U7 需在 apply/归档前回填 3 处。

## 9. 涉及模块

- **backend**：`goal` 包新增 4 个 DTO 文件、`GoalService`、`GoalController`；`GoalRepository` 加 1 个派生方法；无 `schema.sql` / `data.sql` 改动。
- **frontend**：`src/lib/goalsApi.ts`（新）、`src/components/GoalsTab.tsx`（新）及两个测试文件；`App.tsx` 接线；`App.test.tsx` 更新；`api-schema.d.ts` 重新生成。
- **specs**：`homepage-goals-tab`（新）、`homepage-shell`（占位 Scenario 修改）。
- **文档同步（已完成）**：`openspec/shared-contract-baseline.md` 的 C1 已标记为「✅ 已定（U8）」、文件头升 v3、第 6 节追加 v3 修订记录；其余章节未动。

## 10. 与 U7 在途提案的交叉评审（基线 2.1 / 第 5 节）

对象：`openspec/changes/add-homepage-progress-tab/`（proposal / design / tasks / specs，2026-12-04 在途）。结论：**契约无实质冲突，但 U7 有 4 处必须在 apply/归档前回填**。U8 不修改 U7 文件，避免越界；由 U7 自行修订，或经用户确认后再改。

| # | U7 现状 | 与 U8 定稿的差异 | 处理 |
| --- | --- | --- | --- |
| 1 | U7 proposal 依赖段、design 2.2 / 5.2、`specs/homepage-progress-tab/spec.md` 均写「遵循 U8 提案 C1–C3（待定稿）」，design 自检仍写「U8 提案尚未存在」 | U8 已定稿：C1 为 `GoalResponse` 8 字段 + `status ∈ active/archived`；C2 主目标口径不变；C3 起点仍为 `created_at` 日期 | U7 把四处占位/过期表述替换为「遵循 U8 定稿（add-homepage-goals-tab）」并引用具体字段/口径，不得另定 |
| 2 | U7 的 shell delta WHEN 写「目标/复盘/同伴」，proposal 称「目标占位分支保持现状」 | U8 后「目标」不再是占位；U8 delta 的 WHEN 为「进度/复盘/同伴」 | 必须串行：U8 先归档 → U7 以已合入文本为基线把「进度」去掉，最终 WHEN 为「复盘/同伴」；U7 不得把「目标」写回占位 |
| 3 | U7 design 3.4 称 goals 继续走占位；3.5 测试清单要求「目标/复盘/同伴仍为占位」、占位断言改用目标/复盘 | U8 后 goals 分支为真实 `GoalsTab`，占位只剩复盘/同伴 | U7 apply 时只加 progress 分支，**不得回退 goals 分支**；`App.test.tsx` 的占位断言只能针对复盘/同伴 |
| 4 | U7 计划提炼 `PanelCard` / `useRemoteData`，调用点清单基于 U8 之前的 4 个组件 | U8 新增 `GoalsTab` 会再增加卡片类名与取数模式重复（第 6 处 / 第 5 处） | U7 的 DRY 提炼必须把 `GoalsTab` 纳入 `PanelCard` 与 `useRemoteData` 的替换范围，否则违反「第三次重复必须提炼」；若 U7 不纳入，需在 U7 提案说明理由并经确认 |

其余核对：C4 无冲突（U8 不定义统计参数）；C5/C6 无冲突（同用 `LocalDateTime` 与 `/api/home/**`）；D4 两者冒烟都会写库，必须串行执行并各自恢复种子态（U8 恢复 SQL 见 tasks.md 第 8 条）；U7 的「无 active → 空态」与 U8 归档后场景兼容。

**工作区现状（2026-12-04 task 7 校对时）**：U7 后端 `ProgressController` / `ProgressService` / `ProgressResponse` 与前端 `ProgressPage` / `PanelCard` / `useRemoteData` 均已落地，`App.tsx` 已有 progress 分支与 `ProgressPage` 接线；U8 在此基础上只新增 goals 分支，并把占位分支收窄为复盘/同伴。因此上表第 2、3、4 项在代码层已不构成冲突（U7 未回退 goals 分支，且 `GoalsTab` 已复用 `PanelCard`），仅剩 U7 文档层面的 C1–C3 占位与 shell delta 枚举需在 U7 归档前回填。
