# 设计：补签（如实留痕）

## 1. 数据表示：不加字段，用时间差判定

### 1.1 判定规则

```java
// 补签 = 记录时间落在实际日期之后；同日正常打卡不算
boolean backfilled = recordedAt.toLocalDate().isAfter(actualDate);
```

`check_in` 表现有字段已经够用，不新增 `is_backfilled` 列。依据：

- `openspec/project.md` 全局约定「完成率查询层计算，不存冗余字段」，`shared-contract-baseline.md` 1.1 也写明「新增字段必须走变更提案，且需评估对既有 4 个单元的影响」。
- 该标记是从已有事实推导出来的，不是新事实。存一份就等于给同一个事实两个来源，日后必然出现「标记说不算补签、时间说算」的矛盾。

### 1.2 与「补签窗口」的关系

判定只看时间差，不看「隔了几天」，所以任意过去日期都可补。若将来要加窗口限制，只需在服务层加一条日期下界校验，数据层不用改。

## 2. 端点契约

```
POST /api/home/check-in/backfill
Body: { "date": "2026-12-02" }
```

| 情况 | 结果 |
| --- | --- |
| 成功 | 200 `{ "date": "2026-12-02", "backfilled": true }` |
| 无进行中目标 | 409（沿用打卡端点语义，前端文案「还没有进行中的目标，先去创建一个」） |
| 该日已有 done 记录 | 409「这天已经打过卡了」 |
| `date` 为今天 | 400「今天请直接打卡」 |
| `date` 在未来 | 400「不能补签未来的日子」 |
| `date` 早于目标创建日 | 400「这天还没开始这个目标」 |
| `date` 格式非法 | 400（Spring 参数绑定失败，统一走 400） |

写入内容：`goal_id` = 当前 active 目标，`actual_date` = 请求日期，`recorded_at` = 当前时间，`is_downgraded` = false，`status` = `done`。

响应体只回「补了哪天」，不回整份统计：前端补签成功后本来就要重新取数（见 4.2），把统计塞进响应会造出第二份真相。

**为什么不复用 `POST /api/home/check-in` 加个可选日期字段**：那个端点的语义是「今天完成了」，加日期参数会让「今日状态」的返回值含义暧昧（补昨天要不要改今天的完成态？）。两个动作两个端点，参数各自单纯。

## 3. 连带影响：统计、断签、提醒零改动

四处读取打卡事实的地方，全部走 `status=done` 的记录：

| 单元 | 读取方式 | 补签后自动变化 |
| --- | --- | --- |
| `StatsService`（首页摘要 + 月历数字） | `findByGoalIdAndActualDateBetweenAndStatus(..., "done")` | 完成率分子 +1、该日点亮 |
| `ProgressService`（进度页月历） | 复用 `StatsService` 同上 | 同上 |
| `RejoinService`（断签判定） | 最近一次 done 记录 + 漏签天数 | 补上昨天后断签解除、横幅消失 |
| `NudgeService`（低谷规则） | 应打卡日是否有 done | 历史漏签数减少，命中概率下降 |

这四条**不写一行代码**，属于本次设计的一部分：如果有人评审时问「补签是不是也要改断签」，答案是不用，因为它读的是事实本身。

需要显式处理的只有两处 DTO：`StatsResponse.DayCell` 与 `ProgressResponse.MonthDay` 各加一个 `backfilled`（required），供前端做第三种视觉。

## 4. 前端

### 4.1 三态视觉

| 状态 | 外观 | 说明 |
| --- | --- | --- |
| 已打卡（当天记的） | `bg-ink text-on-ink` 实格 | 现状不变 |
| 已打卡（补的） | `bg-ink text-on-ink` 实格 + 右上角 `bg-on-ink` 10px 圆点 | 底色与当天打卡一致，靠角点留痕；原「白底空心」方案在 2026-12-04 验收时被用户否决（看着像没完成） |
| 未打卡（应打卡） | `bg-pill text-muted` 浅灰格 | 现状不变 |
| 未打卡（非应打卡 / 未来） | 透明 + 可选虚线 | 现状不变 |

只用 v2 色板里的 `ink` / `on-ink` / `card` / `pill`，不引入新色相；今日环 `ring-today-ring` 照旧叠加。三态靠「实心无点 / 实心带角点 / 浅灰」区分，灰度下白点与黑底仍有对比，不用红色、不用叉号。

**为什么回退空心**：白底空心格摆在实心黑格旁边会被读成「未完成」，与「已打卡」的事实相反。角点取 10px、右上内缩 6px：首页 24px 矮格子里也一眼可见，与圆角弧仍留黑边（不读成缺角），且与月历日期数字不重叠（实测垂直间距 1.4px、水平 5.4px）。初版 6px 实测偏小且贴圆角，已加大。

### 4.2 交互：月历格点开行内确认

- 可补的格子 = `due && !checkedIn && date < 今天`，渲染为 `button`，`aria-label` 为「补签 12 月 2 日」。
- 点击后在该卡底部出一行确认：「补上 12 月 2 日？补签会在日历上留下记号。」+「确认补签」「取消」。
- 确认 → 调补签端点 → 成功后调用取数封装自带的 `retry()` 重新拉整页；失败 → 行内一句「补签失败，请重试」，按钮恢复可点。
- 请求中按钮文案「补签中…」并禁用。

**为什么用行内确认而不是弹窗**：弹窗要做焦点捕获与 Esc 关闭，属于下一轮的无障碍范围；行内确认两行文字就能表达清楚，且不会遮住刚点的那个格子。

**为什么入口只在进度页**：补签是「回看时发现自己漏了」的动作，进度页的月历正好是回看的地方；首页摘要卡格子小、误触成本高，且首页已有打卡主按钮占据视线焦点。

### 4.3 与现有状态机的关系

进度页用 `useRemoteData(getProgress, [])`，`retry()` 会重跑 effect。补签成功后复用它，不为「补签刷新」再引入一套刷新变量——同一个块的重取就是重试，不需要两种入口。

补签不动今日焦点区的状态（补的是过去），所以不需要通知首页刷新；切回今日 tab 时组件重挂会重新取数。

## 5. 规格增量

### 5.1 `homepage-checkin-action` 新增 Requirement

> **Requirement: 补签端点与留痕**
>
> 系统 SHALL 提供 `POST /api/home/check-in/backfill`，请求体 `{ date }`，为主目标写入该日记录：`actual_date` = 请求日期、`recorded_at` = 当前时间、`status` = done、`is_downgraded` = false。补签 SHALL 不新增数据库字段，`recorded_at` 的日期晚于 `actual_date` 即视为补签；返回 200 `{ date, backfilled: true }`。
>
> - **Scenario: 补上过去漏掉的一天** — WHEN 请求 date 为目标创建日至昨天的某天且该日无 done 记录 THEN 200，该日出现 done 记录且 `recorded_at` 为今天
> - **Scenario: 不能补今天** — WHEN date 为今天 THEN 400「今天请直接打卡」，不写入
> - **Scenario: 不能补未来** — WHEN date 在未来 THEN 400「不能补签未来的日子」，不写入
> - **Scenario: 不能补目标开始之前** — WHEN date 早于目标创建日 THEN 400「这天还没开始这个目标」，不写入
> - **Scenario: 不能覆盖已有打卡** — WHEN date 已有 done 记录 THEN 409「这天已经打过卡了」，不修改原记录
> - **Scenario: 无进行中目标** — WHEN dev-user 无 active 目标 THEN 409，不写入

### 5.2 `homepage-progress-tab` 新增 Requirement

> **Requirement: 月历补签**
>
> 进度页月历 SHALL 把「应打卡、未打卡、早于今天」的格子渲染为可点补签入口，点击后行内两步确认（确认文案「补上 {M月D日}？补签会在日历上留下记号。」+「确认补签」「取消」），确认后才发起补签请求，成功后重新取数。补签格 SHALL 与当天打卡格视觉区分：两者同为 `bg-ink text-on-ink` 实格，补签格右上角额外显示一个 `bg-on-ink` 圆点（不新增色相、不用叉号）。
>
> - **Scenario: 可补格可点** — WHEN 某日 due 且未打卡且早于今天 THEN 该格为可点按钮，其余格子不可点
> - **Scenario: 首次点击不写入** — WHEN 点某可补格 THEN 出现确认行，不发起请求
> - **Scenario: 取消补签** — WHEN 点「取消」THEN 确认行消失，格子保持未打卡
> - **Scenario: 确认补签成功** — WHEN 点「确认补签」且请求成功 THEN 该格变为补签外观，本月完成率与已打卡天数重算
> - **Scenario: 补签失败** — WHEN 请求失败 THEN 行内「补签失败，请重试」，不改变格子
> - **Scenario: 补签中禁用** — WHEN 请求未返回 THEN 按钮文案「补签中…」并禁用

### 5.3 `homepage-progress-summary` 新增 Scenario（不新增 Requirement）

挂在既有「块级四态与无目标隐藏」下会串味，因此挂在「完成率与热力图展示」这条 Requirement 下：

> - **Scenario: 补签格区分** — WHEN 某已打卡日由补签写入（`backfilled=true`）THEN 该格与当天打卡同为 `bg-ink` 实格，但右上角带 `bg-on-ink` 圆点，二者可区分

### 5.4 `visual-theme` 新增 Requirement

> **Requirement: 热力图三态视觉**
>
> 热力图（首页 30 天胶囊格与进度页月历）SHALL 只表达三种已发生状态，且互不混淆：已打卡 `bg-ink text-on-ink`、补签 `bg-ink text-on-ink` + 右上角 `bg-on-ink` 圆点、未打卡 `bg-pill text-muted`；未来与非应打卡日为透明格。三者 SHALL 只用 v2 色板，不引入新色相，不得用红色或叉号表达任何一态。
>
> - **Scenario: 三态可区分** — WHEN 同一月历里同时存在三种状态 THEN 无点实心 / 带角点实心 / 浅灰三者在灰度下仍可区分
> - **Scenario: 补签不引新色** — WHEN 检查补签格样式 THEN 仅用 `ink` / `on-ink` / `card` / `pill`，无新色值

### 5.5 `shared-contract-baseline.md` 1.4 补判定口径（v4 → v5）

在 1.4 打卡记录一节追加：

> 补签**不新增字段**：`recorded_at` 的日期晚于 `actual_date` 即为补签。读取方（Stats / Progress / Rejoin / Nudge）一律按 `status=done` 统计，不区分是否补签；只有展示层需要区分。

同时在第 6 节修订记录追加 v5 一行。基线自身变更按第 0 节约定需经用户确认——本提案即为其确认载体。

## 6. 契约对照（对 `shared-contract-baseline.md`）

| 基线条款 | 本提案 | 说明 |
| --- | --- | --- |
| 1.1 目标数据模型 | 遵循 | 不动 goal 表 |
| 1.2 主目标口径 | 遵循 | 补签同样取「dev-user 的 active 目标中创建最早者」 |
| 1.3 统计口径 | 遵循 | 补签计入 checkedDays；完成率公式不变 |
| 1.4 打卡记录 | **需修订（升 v5）** | 补「补签不新增字段」的判定口径 |
| 1.5 已占用 schema 名 | 遵循 | 新增 `BackfillRequest` / `BackfillResponse`，不与既有名冲突 |
| 1.6 可空字段约定 | 遵循 | 新 DTO 无空字段；`DayCell.backfilled` / `MonthDay.backfilled` 均 required |
| 1.7 端点命名惯例 | 遵循 | `POST /api/home/check-in/backfill`，挂在 `/api/home/**` |
| 1.9 日期与时区 | **需说明** | 判定比较的是两个日期字面值（`recorded_at` 转 LocalDate 与 `actual_date`），不做时区换算，沿用现有 UTC 入库行为 |
| 1.10 展示禁令 | 遵循 | 补签格不使用红色；不引入 streak；补签次数不做统计、不做排名 |

第 2 节待定契约（C1–C7）均已于此前变更定稿，本提案不新增待定项。

## 7. 风险与对策

| 风险 | 说明 | 对策 |
| --- | --- | --- |
| 跨零点误判 | 打卡时 `actual_date` 与 `recorded_at` 分别取 `now()`，理论上跨零点瞬间写入会被判成补签 | 概率在毫秒级；后果仅是格子多一圈描边，不改变任何数字与文案。判定逻辑集中在服务层一处，若日后引入「补签次数上限」等规则，再改为显式字段并做数据回填 |
| `recorded_at` 入库为 UTC | 基线 1.9 记录 nudge 时间入库为 UTC | 判定时两侧都按库中字面值比较，不引入时区换算；测试用固定构造的实体，不依赖当前时区 |
| 补签被当成「洗白」 | 用户可能连续补多天 | 留痕本身就是约束：补过的格子一眼看出是补的；不提供批量补签 |
| 前端类型不同步 | `DayCell` / `MonthDay` 加字段后前端若手写类型会错 | 同一次变更内重新生成前端类型并通过构建；生成前必须启动后端 |
| 月历格变按钮后布局抖动 | 格子从 `span` 变 `button` 可能继承默认样式 | 复用同一套 `flex aspect-square rounded-cell` 类，`button` 显式加 `type="button"` 与 `cursor-pointer` |
| 角点在小格子里看不清 | 白点贴在黑底上，缩小或近视时可能忽略 | 定为 10px、右上内缩 6px，并在 24px 矮格子上实测（截图 `docs/验收截图/补签-13/14`）；若上线后仍难辨，再考虑「角点 + 外描边」加强（仍不引新色相），不回头改空心 |
| 补签与当天打卡被误读为同一状态 | 同为实心后，粗看分不出哪天是补的 | 角点是唯一区分，需在验收时专门看一次；另：不进 streak、不做排行榜，因此「能否一眼区分」只影响自我认知，不引发任何数字后果 |

## 8. 测试策略

| 层 | 用例形态 |
| --- | --- |
| `CheckInService`（后端单测） | 补成功写入 `actual_date`/`recorded_at`/`is_downgraded=false`；今天/未来/目标创建日前各 400；已有记录 409；无目标 409；不改动其他日记录 |
| `StatsService` / `ProgressService` | 同一日由补签写入时 `backfilled=true`；当天打卡时 `backfilled=false`；完成率分子包含补签 |
| 端到端运行验证 | 起后端 → 用 curl 补昨天的签 → 断言 `/api/home/stats` 的 checkedDays +1 且该日 `backfilled=true` → 用 `curl /api/home/rejoin` 确认断签状态随之变化 |
| 前端 API 层 | `backfillCheckIn` 成功返回、400/409 文案翻译 |
| 进度页 | 可补格可点、确认前不发请求、取消复原、确认成功刷新、失败文案、请求中禁用 |
| 首页摘要 | 补签格为实心底 + 右上角角点，与当天打卡（无点实心）可区分 |
| 视觉审计 | grep 补签格类名只出现 `ink`/`on-ink`/`card`/`pill`；无新增字号；无红叉 |
