# Design: add-weekly-review-card

## 方案总述

新增 `review` 包提供只读端点 `GET /api/home/review`，基于既有 `goal` / `check_in` 数据按「完整自然周（周一起算）」计算归因小结，文案由后端固定规则模板生成（沿用 U8 目标体检先例，纯函数、可单测、不引入 Spring AI）；无表结构变更、无 `data.sql` 变更、零写入。前端复盘 tab 新增 `ReviewPage`，消费 `npm run gen:api` 生成的类型，复用 `PanelCard` / `useRemoteData`。

## 1. 契约对照（基线强制）

### 1.1 对基线第 1 节（已固化事实）

| 条目 | 结论 | 说明 |
| --- | --- | --- |
| 1.1 目标数据模型 | **遵循** | 只读 `goal` 既有字段（`created_at` 定周窗口起点）；R3 删除后 `title` / `anchor` 不再读取。不新增、不修改。 |
| 1.2 主目标选取口径 | **遵循** | 复用 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`；不改口径，无 4.2 连带修订。 |
| 1.3 统计口径 | **遵循** | 周完成率沿用「已打卡天数 / 应打卡天数、查询层计算、round 取整」口径，只在周窗口内取子区间；不存冗余字段。 |
| 1.4 打卡记录 | **遵循** | 已打卡 = `status=done` 按 `actual_date` 去重（含降级）；补签判定 = `recorded_at` 日期晚于 `actual_date`；`skipped` 不计入。不新增字段；**不新增仓储查询**——规则只用 done 记录，直接复用既有 `findByGoalIdAndActualDateBetweenAndStatus`（基线 1.4：新增查询前先确认能否复用）。 |
| 1.5 已占用 schema 名 | **遵循** | 新名称 `ReviewResponse` / `ReviewWeekView` 不与表中任何名称撞名。 |
| 1.6 可空字段约定 | **遵循** | 本 DTO 全字段非空（字符串模板必有值），均 `requiredMode = REQUIRED`；不产生可空对象字段。 |
| 1.7 端点命名惯例 | **遵循** | `GET /api/home/review`，挂 `/api/home/**`。 |
| 1.8 运行环境事实 | **遵循** | 不改端口 / 数据源 / 初始化配置；无新表。 |
| 1.9 日期与时区 | **遵循** | 全部日期语义为 `LocalDate`，周窗口按服务端时区的"今天"推导；不触碰 DATETIME 时区行为（补签判定比较的是 `recorded_at.toLocalDate()` 与 `actual_date`，与既有读取方同法）。 |
| 1.10 展示禁令 | **遵循（经用户 2026-12-04 拍板收敛措辞）** | 不出现 streak / 连续天数；**对外文案一律不提「漏」字与漏卡天数**（原稿的「漏 {N} 天」已推翻：1.10 禁止断签天数类数字且明令"不得据此派生任何统计"，全站唯一例外是断签横幅），改用已固化的「打卡 {X} / 7 天」与完成率口径；漏卡天数仅作后端内部判定量，不进入 DTO。补签天数属已打卡记录的属性（与 `backfilled` 格子留痕同源），不属漏卡计数。不标红、不叉号、不羞辱。 |
| C4（区间参数风格） | **遵循** | 沿用进度页的 query 参数风格：`weeks` 整数、缺省/越界取默认值、不混用路径参数。 |
| C5 / C6 | **遵循** | `LocalDate` 语义；`/api/home/**`。 |

## 2. 后端设计

### 2.1 DTO（OpenAPI 契约）

```java
// review/ReviewResponse.java
public record ReviewResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ReviewWeekView> weeks) {

    public record ReviewWeekView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekStart, // YYYY-MM-DD（周一）
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekEnd,   // YYYY-MM-DD（周日）
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String whatHappened, // 第一行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String possibleWhy,   // 第二行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String tryNext,       // 第三行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String ruleHit) {     // 命中规则标识，供测试与排障
    }
}
```

- 嵌套 record 惯例与 `StatsResponse.DayCell` / `GoalCheckupResponse.GoalWarning` 一致。
- **不返回 `checkedDays` / `missedDays` 原始数字**：天数已嵌在 `whatHappened` 文案里，页面无其它消费方（YAGNI）；尤其 `missedDays` 不得外泄——它属 1.10 禁示的漏卡计数，一旦进契约就可能被前端拿来展示。
- 三行文案全量由后端模板生成（先例：U8 体检的 `message` / `suggestion`、U6 Nudge 的 `content`）；前端不复制规则、不拼装归因语义。
- `ruleHit` 仿 `NudgeView.ruleHit` 的既有先例，为字符串标识，非枚举类，无扩展点。

### 2.2 端点

`GET /api/home/review?weeks={n}`

- `weeks`：整数，范围 1–8，缺省或越界取 8（与进度页趋势默认区间对齐，开放问题 O1 建议值）。
- 返回：满足 2.3 周窗口的完整周，**按周倒序**（最新一周在前），最多 `weeks` 个。
- 无 active 目标或无可回顾的完整周：200 + `weeks: []`（先例：progress 无目标返回 200 空数据）。
- 只读，无任何写操作；错误沿用 `ResponseStatusException` 惯例（本端点正常路径只有 200）。

### 2.3 周窗口与取数

- 设今天为 `today`：最近一个**已结束**的完整周为 `[上周一, 上周日]`，即 `lastMonday = today.with(DayOfWeek.MONDAY).minusWeeks(1)`，向前推共 `weeks` 个窗口。
- 周期性与进度页趋势同起点惯例（周一起算），但**只收录完整落在 `[goal.created_at.toLocalDate(), today]` 区间内的周**（即 `weekStart >= 目标创建日` 且 `weekEnd < today` 的周）：目标创建不满一个完整周时无周报，避免残周误导。本周（进行中的自然周）永不出卡。
- 取数：**不新增仓储方法**，直接复用 `CheckInRepository` 既有的 `findByGoalIdAndActualDateBetweenAndStatus(goalId, weekStart, weekEnd, "done")`；missed / downgraded / backfilled 均在服务层从这批 done 记录内存推导（7 天窗口减去 done 日期集合即未打卡日）。

### 2.4 归因规则（定稿，含 O2；对外措辞不提「漏」）

后端内部量（均不进入 DTO）：`checkedDays` = done 去重天数（降级计入）；`missedDays` = 7 − checkedDays；`downgradedDays` = done 且 `is_downgraded=true` 的去重天数；`backfilledDays` = done 且 `recorded_at.toLocalDate()` 晚于 `actual_date` 的去重天数；`ratePercent` = `round(checkedDays * 100 / 7)`。

按 R1 → R2 → R4 顺序**命中第一条即停**（R3 本期不做，见本节末）；全不命中先记默认结论，再叠加 R5（唯一可与其它规则同时生效的行）：

| 规则 | code | 内部判定（O2 建议阈值） | possibleWhy（第二行） | tryNext（第三行） |
| --- | --- | --- | --- | --- |
| R1 出勤偏低 | `low_attendance` | `missedDays >= 3` | 「本周只打卡了 {checkedDays} 天，任务量可能还是偏重」 | 「把每天的任务降到 15 秒能完成的最小动作，先保住节奏」 |
| R2 全靠最小动作 | `all_downgraded` | `checkedDays >= 1` 且 `downgradedDays * 2 >= checkedDays` | 「打卡的 {checkedDays} 天里有 {downgradedDays} 天用的是最小动作，状态普遍偏紧」 | 「看看是时间不够还是任务太重，挑一个方向调，而不是硬撑完整量」 |
| R4 靠补签凑 | `mostly_backfill` | `backfilledDays >= 2` | 「本周有 {backfilledDays} 天是事后补上的，当天可能顾不上记」 | 「把打卡挪到当天必然发生的那件事之后，减少回头补的情况」 |
| R5 完成率偏低 | `low_rate` | `checkedDays * 2 < 7`（即 < 50%，**叠加**不抢占 R1、R2、R4） | ——（不产出第二行） | 追加「本周完成率 {ratePercent}%，比想象中低，先从最容易的一天恢复」并入 tryNext |
| 兜底 | `steady` | R1、R2、R4 全不命中且未触发 R5 | 「节奏平稳，没看出特别的模式」 | 「保持现在的安排就行，不用加量」 |

> **R3「断在固定日子」本期删除（用户 2026-12-05 拍板）**：原判定「某个星期几在漏卡日中出现 ≥ 2 次」在单周窗口内恒不成立——一个自然周里每个星期几只出现一次，该分支永远取不到。要让它成立必须跨周比对，与本节末「不做跨周对比」的既定边界冲突，故整条删除（连带 O3 的锚点引用句式一并作废；`goal.anchor` 本能力不再读取）。将来若确需「连着几周都断在同一天」，随新提案重新设计跨周口径。

- `whatHappened`（第一行）固定为「打卡 {checkedDays} / 7 天」——与首页 / 进度页已有的「已打卡 X / 应打卡 Y 天」同源同口径；**不再重复周区间日期**（区间由卡内周定位行给出，同一张卡内不说两遍），也不出现漏卡天数。
- 边界测试值定死：`missedDays=2` 不触发 R1、`=3` 触发；R2 只在打卡 5 天及以上时可达（打卡 4 天必漏 3 天，先被 R1 抢占），故取 `checkedDays=5, downgradedDays=3` 触发、`checkedDays=5, downgradedDays=2` 不触发；`backfilledDays=1` 不触发 R4、`=2` 触发。
- 已知漏判（写入 spec，同 U8 先例）：规则不看 skipped 单独归因、不做跨周对比——单周固定模板的可接受边界。
- 措辞审计（硬）：模板中不得出现「漏」「连续」「坚持」「加油」「失败」；可出现的数字只有打卡天数、降级天数、补签天数、完成率。

### 2.5 ReviewService

纯函数式：`ReviewService.weekly(int weeks)` → `ReviewResponse`。读 `GoalRepository`（既有主目标查询）+ `CheckInRepository`（**仅复用既有方法，本次不改仓储接口**），不写库、不注入其它 Service。规则实现为包内私有方法，不建规则引擎抽象（YAGNI：只有 6 条固定规则，无扩展计划）。

## 3. 前端设计

> 页面结构、状态矩阵（P1–P7 页面态 × B1–B5 翻阅态）、交互流向（F1–F6）、控件复用清单均以 [docs/交互规格-周度归因小结卡.md](../../../docs/交互规格-周度归因小结卡.md) 为准；本节只记录影响实现拆分的结论，不重述细节。

- 交互稿的 T1（翻阅用卡内底部两按钮）、T2（周区间行带「上周 / 前 N 周」相对表述）已采纳；T3（导航图标选型）待用户拍板，不阻塞实现（默认 `BookOpen`）。
- 新增一个后端侧约束（T2 连带）：卡片需要「前 N 周」的相对定位，而 `weekStart` 已足以由前端用「与首项的数组下标」推导（第 1 项=上周），**不新增字段**。

### 3.1 reviewApi.ts

```ts
export type ReviewData = components['schemas']['ReviewResponse']
export type ReviewWeek = components['schemas']['ReviewWeekView']

getReview(weeks?: number): Promise<ReviewData> // 非 2xx / 网络异常 → 抛「加载失败，请稍后重试」
```

fetch 模式与 `progressApi` / `goalsApi` 一致；类型全部来自 `api-schema.d.ts`，不手写后端字段。

### 3.2 ReviewPage.tsx

- **取数**：挂载时 `getReview()`（默认 8 周），经 `useRemoteData`；P1 → 1 块 `BlockSkeleton`；P4 → `BlockFallback` 单张失败块（含 P5「重试中…」禁用态）；P3 → 空态。
- **卡内结构**（5 块）：`PanelCard` 基座 → 周区间行（`text-label-sm text-muted`，「{起}–{止} · 上周」/「… · 前 {i} 周」，i = 当前项在倒序数组中的下标）→ 三个浅底行块（`bg-pill/60` + `rounded-cell`，沿用补签确认行的卡内区块语言：标签 12px 弱化「本周」「可能为什么」「下周试一个」+ 正文 `text-body-md`）→ 翻阅行。
- **翻阅**（B1–B5）：翻阅索引为组件内 `useState`，默认展示列表第 1 张（最新周）；「查看上一周」逐张向前，在 N=1 或 i=N 时不渲染；「返回最新」仅在 i>1 时渲染。切换不发请求、不出骨架、不改导航态。
- **三行内容**：原样渲染后端 `whatHappened` / `possibleWhy` / `tryNext` 三个字段，不做字符串拼接与条件判断（R5 的两句由后端在同一字段内给出）；长文案自然换行 `break-words`，不截断。
- **空态**：`weeks` 为空数组 → 中性文案「还没有可复盘的完整一周」+「去今日打卡」（`onGoToToday` 切 today tab，先例：进度页空态跨 tab 跳转）；无 active 目标与目标不满一周共用此态（接口同为空数组）。
- **视觉**：仅既有 token（`card / ink / muted / pill / hairline`）与字阶中的 `text-label-sm` / `text-body-md`；无新色相；漏卡不标红。

### 3.3 App.tsx 接线（基线：rework-homepage-first-screen 已归档，2026-12-04）

- 基线现状（已核实）：主规格 `openspec/specs/homepage-shell/spec.md` 现文本为底栏 3 入口（今日/进度/目标）、「复盘与同伴为弱化占位入口」整条已删除、「不出现占位入口」Scenario 已存在；代码侧 `App.tsx` / `BottomNav.tsx` 已同步为该形态。
- 本变更：新增 `tab === 'review'` → `<ReviewPage />`；`BottomNav.tsx` 的 `TabId` 增加 `'review'`、`items` 加第 4 项「复盘」（非弱化样式，选中态沿用 ink 实心胶囊惯例，图标建议 `BookOpen`，线稿 `strokeWidth 1.8`）；不恢复任何占位分支与「即将上线」文案。
- 入口加回方式严格沿 rework delta 的 Migration 约定：「随该能力的变更提案一并把入口加回 `图标底部导航` Requirement 并补 Scenario」——本变更即那个提案。
- `App.test.tsx`：mock `@/lib/reviewApi`（beforeEach 默认成功空数组）；补「导航含复盘入口」「点复盘展示周报面板且选中态」「切到进度/目标不触发 getReview」断言。

## 4. spec delta 拆分（C7）

1. **新增** `specs/weekly-review/spec.md`：端点契约、周窗口口径、五条规则（含边界 Scenario）、页面展示与翻阅 / 空态 / 失败态、视觉约束。
2. **修改** `specs/homepage-shell/spec.md`（**rework 已于 2026-12-04 归档**，故本增量直接以 `openspec/specs/homepage-shell/spec.md` 现文本为基线），共两条 Requirement：
   - 「底部导航切换面板」：入口清单由 rework 后的"今日/进度/目标 三个可用 tab"改为四个（加回"复盘"）并补 Scenario「切换到复盘」。**这条是遗漏风险点**：rework 明言不改此条，若不一起改，加第 4 入口后规格会自相矛盾。
   - 「图标底部导航」：入口清单由「今日/进度/目标」改为「今日/进度/目标/复盘」共 4 入口等分，“不出现占位入口” Scenario 只余「同伴」；其余句不改。
   - rework 已删除的「复盘与同伴为弱化占位入口」**不恢复**——复盘以真实入口身份回归，同伴维持删除态（将来做同伴时同样随能力提案加回）。
   - 「内容卡片基座」「默认展示今日面板」「移动端优先布局」不动。
   - 入口加回严格走 rework delta 预留的 Migration 路径（“随该能力的变更提案一并把入口加回”），不重开导航结构讨论。
3. **修改** `specs/visual-theme/spec.md`（共两条 Requirement）：「组件语言」——该条写死底部导航"含 5 个入口"，rework 收缩为 3 入口时未同步，本变更后实为 4 入口；修法是把入口数量交回 `homepage-shell` 单点维护（不重复写数字）。「形状与阴影」——只改 Scenario 里的面板清单（"占位面板"已由 rework 删除、本变更又新增复盘面板），圆角/描边/阴影定义本身不动。
4. **不修改**：`homepage-today-focus`、`homepage-checkin-action`、`homepage-progress-summary`、`homepage-progress-tab`、`homepage-goals-tab`、`homepage-rejoin-banner`、`homepage-nudge-card`、`http-server`、`api-type-alignment`。
5. **基线**：本提案实现归档时第 6 节追加 **v8** 记录（v6 已被 `parallel-dev-contract.md` 占用、v7 已被 1.5 补录 `GoalWarning` 占用），同步 1.5（`ReviewResponse` / `ReviewWeekView`）、1.7（新端点）。除此之外基线正文不改（无新待定契约；1.10 展示禁令**不新增例外**——周报措辞已收敛到禁令之内）。

## 5. 关键取舍

| 取舍点 | 选择 | 理由 |
| --- | --- | --- |
| 文案生成位置 | 后端模板 | 归因语义是业务判定，需 Java 单测覆盖边界；前端只展示（与 U8 体检、U6 Nudge 同侧）。 |
| 返回形态 | 一次返回多周列表 | 翻历史不二次请求；周数据 ≤ 8 × 100 字节量级，无分页必要。 |
| 残周处理 | 只收录完整周 | 用户拍板"上一个完整周"；半周的完成率会算出吓人的数字。 |
| 规则结构 | 顺序命中 + R5 叠加，无规则表抽象 | 5 条固定规则直接 if 链最白话；建抽象属 YAGNI。 |
| `ruleHit` 字段 | 保留 | 有 `NudgeView.ruleHit` 先例，测试断言与排障直接受益；不对外展示。 |
| 复盘入口导航态 | 转正后取消 55% 弱化 | 壳规格中弱化语义即"未上线"，功能上线后继续弱化反而错误。 |
| 周报落点 | 不做任何按钮联动 | 用户拍板纯展示（原 O3 的锚点联动随 R3 删除一并作废）。 |

## 6. 涉及模块与依赖检查

- 依赖 `goal`（主目标口径，1.2）、`check_in`（done / skipped / is_downgraded / 补签判定，1.4）、周一起算的周口径（`homepage-progress-tab` 已固化「周以周一为起点」）——均已读过对应 spec 并严格沿用，未另定任何格式。
- 被依赖模块无需修订：现有字段与判定口径完全够用（`is_downgraded` 虽未进任何响应 DTO，本次也只在后端规则内部使用，不新增暴露——避免连带前端类型语义扩张）。
- **并行冲突检查**：原先与本变更撞 `homepage-shell` 面的 `rework-homepage-first-screen`（删除复盘/同伴占位入口、导航收窄 3 入口）**已于 2026-12-04 实现并归档**，串行约束已满足；本设计全部 shell 条目已按归档后的主规文本逐条校对。另需注意：`visual-theme`「组件语言」仍写“含 5 个入口”、「形状与阴影」Scenario 仍提“占位面板”，属 rework 未连带修正的遗留漂移，由本变更的 visual-theme delta 消除（已写入第 4 节）。当前 `openspec/changes/` 无其他在途提案。
