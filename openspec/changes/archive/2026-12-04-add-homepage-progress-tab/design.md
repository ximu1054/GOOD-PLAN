# Design: add-homepage-progress-tab

## 方案总述

复用既有 `goal` / `check_in` 数据，不新增表：**月度数字直接复用 `StatsService`**（保证与今日 tab 完全同口径），在其上补两层新信息——整月月历网格（含 `due` 标记）与最近 8 周趋势；前端新增 `ProgressPage`，趋势折线用内联 SVG 手写，不引图表库。

## 1. 端点与参数（C4 由本提案定稿）

```
GET /api/home/progress?weeks=8
```

- `weeks`：整数，取值范围 **1–52**；缺省或越界（≤0、>52）**回退 8**，不报错；非整数字符串由 Spring 参数转换返回 400（不额外处理）。
- 不使用 `goalId`（D1 单 active 目标）、不使用路径参数。U8 若需要按目标筛选，沿用"query 参数"这一风格（C4）。
- 端点挂在 `/api/home/**`（C6）。

## 2. 后端：`stats` 包增量

### 2.1 DTO（schema 名避开基线 1.5 已占名）

```java
public record ProgressResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) MonthHeatmap month,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<WeekPoint> trend) {

    public record MonthHeatmap(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String month,      // YYYY-MM
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int ratePercent,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int checkedDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dueDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MonthDay> days) {}

    public record MonthDay(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String date,       // YYYY-MM-DD
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean due,       // 是否应打卡日
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean checkedIn) {}

    public record WeekPoint(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekStart,  // 周一 YYYY-MM-DD
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int ratePercent,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int checkedDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dueDays) {}
}
```

- 本次**没有对象类型可空字段**（`month` 恒存在，无目标时为空统计），因此不需要 1.6 的 `nullable = true` 写法；所有字段按 1.6 标注 `requiredMode = REQUIRED`。
- `ProgressResponse` / `MonthHeatmap` / `MonthDay` / `WeekPoint` 均未出现在 1.5 已占用名单中。

### 2.2 `StatsService` 包内重载（复用而非复制月度口径）

```java
StatsResponse getStats(LocalDate today) {
    Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
            .orElse(null);
    return getStats(goal, today);
}

/** goal 为 null 时返回空统计；月度口径与 homepage-progress-summary 完全一致。 */
StatsResponse getStats(Goal goal, LocalDate today) { /* 现有实现原样搬入 */ }
```

行为不变，既有 `StatsServiceTest` 不改动。主目标口径仍是 1.2 的派生查询（C2 待 U8 定稿）。

### 2.3 `ProgressService`

构造注入 `GoalRepository` / `CheckInRepository` / `StatsService`；私有辅助 `queryDoneDates(goalId, start, end)` 封装 1.4 的 `findByGoalIdAndActualDateBetweenAndStatus(..., "done")` 并按 `actual_date` 去重为 `Set<LocalDate>`。

```java
public ProgressResponse getProgress(int weeks) {
    return getProgress(LocalDate.now(), weeks);   // 可测性先例同 StatsService/RejoinService
}

ProgressResponse getProgress(LocalDate today, int weeks) {
    int w = (weeks >= 1 && weeks <= 52) ? weeks : 8;
    Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
            .orElse(null);
    YearMonth ym = YearMonth.from(today);
    if (goal == null) {
        return new ProgressResponse(new MonthHeatmap(ym.toString(), 0, 0, 0, List.of()), List.of());
    }

    LocalDate goalStart = goal.getCreatedAt().toLocalDate();
    StatsResponse monthStats = statsService.getStats(goal, today);      // 月度数字复用
    Set<String> checkedDates = monthStats.days().stream()
            .filter(StatsResponse.DayCell::checkedIn)
            .map(StatsResponse.DayCell::date)
            .collect(toSet());

    // 整月网格：当月 1 日 → 月末，全部自然日
    LocalDate monthStart = ym.atDay(1);
    LocalDate monthEnd = ym.atEndOfMonth();
    List<MonthDay> days = monthStart.datesUntil(monthEnd.plusDays(1))
            .map(d -> {
                boolean due = !d.isBefore(goalStart) && !d.isAfter(today);
                return new MonthDay(d.toString(), due, due && checkedDates.contains(d.toString()));
            })
            .toList();

    // 趋势：最近 w 个自然周（周一起始），只保留与目标周期有交集的周
    LocalDate currentWeekStart = today.minusDays(today.getDayOfWeek().getValue() - 1);
    LocalDate earliestWeekStart = currentWeekStart.minusWeeks(w - 1);
    LocalDate trendQueryStart = earliestWeekStart.isBefore(goalStart) ? goalStart : earliestWeekStart;
    Set<LocalDate> trendDone = queryDoneDates(goal.getId(), trendQueryStart, today);
    List<WeekPoint> trend = new ArrayList<>();
    for (LocalDate ws = earliestWeekStart; !ws.isAfter(currentWeekStart); ws = ws.plusWeeks(1)) {
        LocalDate s = ws.isBefore(goalStart) ? goalStart : ws;
        LocalDate e = ws.plusDays(6).isAfter(today) ? today : ws.plusDays(6);
        if (s.isAfter(e)) continue;                            // 与目标周期无交集，不补零周
        int due = (int) DAYS.between(s, e) + 1;
        int checked = (int) trendDone.stream().filter(d -> !d.isBefore(s) && !d.isAfter(e)).count();
        trend.add(new WeekPoint(ws.toString(), Math.round(checked * 100f / due), checked, due));
    }

    return new ProgressResponse(
            new MonthHeatmap(ym.toString(), monthStats.ratePercent(), monthStats.checkedDays(),
                    monthStats.dueDays(), days),
            trend);
}
```

要点：

- **月度数字与今日 tab 严格一致**（同一 `StatsService`、同一 done 去重口径）；整月网格只额外标注 `due`（创建日前 / 未来日为 false），不改变统计基数。
- **趋势查询**只发一次 `findByGoalIdAndActualDateBetweenAndStatus(goalId, trendQueryStart, today, "done")`（1.4 既有方法，不新增 Repository 方法），覆盖区间 `[max(创建日, 最早周周一), 今天]`。
- **目标创建不足 w 周**时，早于创建周的周被跳过（`s > e`），不补零周——避免把"目标还没开始"画成 0% 造成失败暗示。
- 周切片口径：`due = 与 [创建日, 今天] 的交集天数`，`checked = 交集内 done 去重天数`，`ratePercent` 四舍五入。
- `statsService.getStats(goal, today)` 与趋势各查一次打卡记录（2 次查询，互不耦合），不做缓存/合并（YAGNI）。

### 2.4 `ProgressController`

```java
@RestController
public class ProgressController {
    @GetMapping("/api/home/progress")
    public ProgressResponse progress(@RequestParam(defaultValue = "8") int weeks) {
        return progressService.getProgress(weeks);
    }
}
```

### 2.5 后端测试清单

`ProgressServiceTest`（真实 `StatsService` + mock 两个 Repository，"今天"固定 2026-12-15 周二）：

1. 月中创建（12-10）→ `month.dueDays=6 / checkedDays=4 / ratePercent=67`；`month.days` 31 项，12-10..15 为 `due=true`，其余 false；
2. 上月创建（11-20）→ 月度起点仍为 12-01、`dueDays=15`，`days` 仍 31 项；
3. 目标早于 8 周 → `trend` 8 点、`weekStart` 升序、末点 `2026-12-14`、末段 `dueDays=2`；
4. 目标创建于 4 周前 → `trend` 从创建当周起，不补零周；
5. `weeks=12` → 12 点；`weeks=0`、`weeks=53` → 回退 8 点；
6. 无目标 → `month.dueDays=0`、`days=[]`、`trend=[]`；
7. 降级计入 / 同日多条去重 / skipped 不计（断言对应 `MonthDay.checkedIn`）；
8. 主目标口径：`verify` 调用 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`。

`ProgressControllerTest`（`@WebMvcTest`）：默认请求服务收到 `weeks=8`；`?weeks=12` 服务收到 12；响应契约字段（`month.month`、`month.days[0].due`、`trend[0].weekStart`）可序列化。

## 3. 前端

### 3.1 `progressApi.ts` 增量

```ts
export type ProgressData = components['schemas']['ProgressResponse']

export async function getProgress(weeks = 8): Promise<ProgressData> {
  const res = await fetch(`/api/home/progress?weeks=${weeks}`)
  if (!res.ok) throw new Error(`请求失败：${res.status}`)
  return res.json()
}
```

类型只能来自 `npm run gen:api`（1.6 / AGENTS.md），禁止手写字段。

### 3.2 REFACTOR：`PanelCard` 与 `useRemoteData`（DRY）

- `PanelCard`：`rounded-3xl border border-border bg-card p-6 shadow-[0_8px_24px_rgb(58_46_38/0.05)]` 已重复于 `ProgressSummary`（2 处）、`RejoinBanner`、`NudgeCard`、`App` 占位；合并为 `src/components/PanelCard.tsx`（`testId` / `className` 透传），替换全部调用点。
- `useRemoteData`：`data / failed` + `useEffect(fetcher, deps)` 模式在三个组件中完全相同，新增 `ProgressPage` 将是第 4 次 → 提炼 `src/lib/useRemoteData.ts`；`NudgeCard` 的 `hidden` 重置改为独立一行 `useEffect`。
- 验收：所有既有测试保持绿、组件渲染行为与视觉类名不变；`App.test.tsx` 的占位面板断言改为对 `PanelCard` 容器（`data-testid` / `section`）断言。

### 3.3 `ProgressPage.tsx`

- 取数：`const { data, failed } = useRemoteData(getProgress, [])`（切到进度 tab 即挂载取数；打卡后切回自然是最新数据）。
- 分支：`failed` → `PanelCard` 内「加载失败，请稍后重试」；`!data` → `null`；`data.month.dueDays === 0` → `PanelCard` 内「还没有进行中的目标」；两处文案均居中展示（与壳的占位面板视觉一致）；否则两张卡片。
- 卡片一「本月完成率」：
  - 标题 12px 弱化；百分比 28px/600；说明行 `已打卡 X / 应打卡 Y 天` 12px 弱化；
  - 月历网格：`grid-cols-7`，首行星期表头「一 二 三 四 五 六 日」（12px 弱化）；
  - 前导空格：`offset = (new Date(year, month - 1, 1).getDay() + 6) % 7`（周一为一周起点）；
  - 格子 `aspect-square rounded-[6px]`：`due && checkedIn` → `bg-primary`；`due && !checkedIn` → `bg-secondary`；`!due` → `bg-transparent`（不可见占位，保证网格对齐）。
- 卡片二「完成率趋势」：
  - 标题 12px 弱化，说明「按周统计」12px 弱化；
  - 内联 SVG `viewBox="0 0 320 120"`，绘图区 `padL=40 / padR=20 / padT=12 / padB=22`：初稿 `28 / 8 / 10 / 22` 在冒烟实测中被裁切（纵轴「100%」左侧溢出 `viewBox` 显示为「00%」、末周「11/30」右侧溢出显示为「11/3」）；改为首末标签用 `start/end` 对齐后又与相邻周标签重叠约 8 单位。最终方案：所有周标签统一 `text-anchor="middle"`，留白加至 `padL=40 / padR=20`（绘图区 260，8 周点间距 ≈37.1 > 标签宽 ≈30.6，不重叠且首末标签均在框内）、`padT=12`（避免「100%」上沿出界）；
  - `x(i) = padL + (n === 1 ? plotW / 2 : plotW * i / (n - 1))`，`y(rate) = padT + plotH * (1 - rate / 100)`；
  - 0 / 50 / 100 三条参考线（`stroke-border`）+ 12px 标签；折线 `stroke-primary` 2px，数据点 `fill-primary` r=3；横轴标签 `M/D`（weekStart 格式化）；
  - 颜色只用既有 token（`primary / secondary / border / muted-foreground`），无新色相，无第 6 种字号；无 tooltip / 动画（YAGNI）。
- 两张卡片外层均用 `PanelCard`（`data-testid="month-heatmap"` / `"trend-chart"`）。
- **壳约束（homepage-shell）**：`ProgressPage` 仍渲染在 `App` 的 `<main>` 滚动容器内（与今日面板同一容器），**不新增独立滚动区**；`main` 已有的底部留白（`pb-20`）保持不变；SVG 宽度 100%、月历不横向溢出，≤480px 无横向滚动；不触碰品牌栏 / 底部导航 / 占位分支结构；进度页不新增固定定位或高层级 `z-index`，不遮挡固定导航。

### 3.4 `App.tsx` 接线

`tab === 'progress'` → `<ProgressPage />`；`goals` 渲染 U8 已落地的 `GoalsTab`（本变更不动、不回退）；`review` / `buddy` 继续走占位分支（不渲染 `ProgressPage`、不发起任何请求）；默认 tab 仍为 `today`。壳不取数（`homepage-shell`）。本轮只改 `main` 内的进度分支，品牌栏、底部导航、`main` 容器与其它 tab 渲染路径零改动。

### 3.5 前端测试清单

- `progressApi.test.ts`：`getProgress()` 请求 `/api/home/progress?weeks=8`；`getProgress(12)` 请求 `?weeks=12`；非 2xx 抛错。
- `ProgressPage.test.tsx`：两张卡片与标题/百分比/说明行渲染；月历渲染 31 个日格（`month.days.length`），已打卡格 `bg-primary`、未打卡 `bg-secondary`、`due=false` 透明；趋势圆点数 = `trend.length`；无 `/连续|streak/` 文案；无目标空态；取数失败兜底。
- `App.test.tsx`：点击"进度"展示 `ProgressPage`（mock `getProgress`）且导航选中态正确（进度选中、今日取消选中）、不出现「进度功能即将上线」；默认仍选中"今日"并展示今日面板；复盘/同伴仍为占位且切到复盘/同伴时 `getProgress` **未被调用**（shell「不发起任何网络请求」）；目标 tab 渲染 U8 的 `GoalsTab`、不打占位文案（U8 已落地，本变更不回退）；进度 tab 下品牌栏与底部导航仍在；打卡后切 tab 再切回状态保持；占位面板断言只用复盘/同伴 tab。

## 4. spec 增量（apply 前写入 change 目录，归档时合入 `openspec/specs/`）

### 4.1 新能力 `homepage-progress-tab`

```markdown
# homepage-progress-tab Specification

## Purpose

进度 tab 完整页：以整月月历热力图 + 周完成率趋势呈现"断签不清零"，让漏一天可见但不致命；只读 Goal / CheckIn，查询层计算，不新增表。

## Requirements

### Requirement: 进度数据端点与响应契约

系统 SHALL 提供 `GET /api/home/progress`，查询参数 `weeks` 为整数、范围 1–52、缺省或越界取 8。响应 SHALL 为 `{ month, trend }`：

- `month`：`{ month: YYYY-MM, ratePercent, checkedDays, dueDays, days }`；`days` 覆盖当月全部自然日、按日期升序，每项 `{ date: YYYY-MM-DD, due, checkedIn }`；`due=true` 表示日期落在应打卡区间（目标创建日至今天，含两端）；月度数字口径与 homepage-progress-summary 完全一致。
- `trend`：按周升序，每项 `{ weekStart, ratePercent, checkedDays, dueDays }`；周以周一为起点；只包含与目标周期有交集的周，最多 `weeks` 个，不补零周；`dueDays` 为与目标周期交集的天数，`checkedDays` 为交集内 done 记录去重天数，`ratePercent` 四舍五入。
- 主目标选取与应打卡起点遵循 U8 定稿契约（`add-homepage-goals-tab`；基线 C1–C3）：目标 DTO 为 `GoalResponse { id, title, description, miniAction, anchor, status, createdAt, archivedAt }`、`status ∈ active / archived`；主目标为「dev-user 的 active 目标中创建最早者」（只允许 1 个 active，C2 口径不变）；应打卡起点为 `goal.created_at.toLocalDate()`，不新增 `startDate`（C3）。

#### Scenario: 月中创建目标
- **WHEN** 主目标创建于 2026-12-10，今天 2026-12-15，区间内 4 天有 done 记录
- **THEN** month.dueDays=6、checkedDays=4、ratePercent=67
- **AND** month.days 含 12-01 至 12-31 共 31 项，12-10 至 12-15 的 due=true，其余 due=false

#### Scenario: 上月创建目标
- **WHEN** 主目标创建于 2026-11-20，今天 2026-12-15
- **THEN** month.dueDays=15、起点为 12-01，month.days 仍为 31 项

#### Scenario: 趋势按周切片
- **WHEN** 目标创建早于 8 周前，今天为 2026-12-15（周二）
- **THEN** trend 返回 8 个周点，weekStart 升序，最后一项为 2026-12-14
- **AND** 最后一周 dueDays=2（部分周只计到今天）

#### Scenario: 目标创建不足 8 周
- **WHEN** 目标创建于 4 周前
- **THEN** trend 只返回创建当周至本周的周点，不补零周

#### Scenario: weeks 参数
- **WHEN** 请求 `?weeks=12`
- **THEN** 最多返回 12 个周点
- **WHEN** 请求 `?weeks=0`、负数或大于 52
- **THEN** 按缺省 8 处理并返回 200

#### Scenario: 无进行中目标
- **WHEN** dev-user 无 active 目标
- **THEN** 返回 200，month.dueDays=0、month.days=[]、trend=[]

### Requirement: 已打卡判定口径

系统 SHALL 以 status=done 的记录按 actual_date 去重判定已打卡；降级记录计入；skipped 不计入；不提供任何连续天数（streak）字段。

#### Scenario: 降级与 skipped
- **WHEN** 某日仅有降级 done 记录
- **THEN** 该日 checkedIn=true 且计入
- **WHEN** 某日仅有 skipped 记录
- **THEN** 该日 checkedIn=false

### Requirement: 进度面板展示

应用 SHALL 在用户切换到"进度"tab 时展示进度面板，含本月完成率热力图卡与完成率趋势卡；取数由面板自身发起，壳不取数。

#### Scenario: 本月热力图
- **WHEN** 进入进度 tab 且 month.dueDays>0
- **THEN** 展示「本月完成率」、百分比（28px/600）与「已打卡 X / 应打卡 Y 天」
- **AND** 展示 7 列（周一起始）月历网格与星期表头，当月每日占一格
- **AND** 已打卡日为暖橙实格、应打卡未打卡为空格、due=false 的日期无可视图格
- **AND** 不出现红色、叉号或连续天数

#### Scenario: 完成率趋势
- **WHEN** 进入进度 tab 且 trend 非空
- **THEN** 展示「完成率趋势」折线，横轴为周、纵轴仅完成率 0–100%
- **AND** 说明为「按周统计」，不出现连续天数或其它指标纵轴

#### Scenario: 进度面板替换占位
- **WHEN** 用户点击底部导航"进度"
- **THEN** 内容区展示进度面板，不再出现「进度功能即将上线」
- **AND** 品牌栏与底部导航保持可见，「进度」为选中态、「今日」取消选中态

#### Scenario: 移动视口浏览
- **WHEN** 用户在宽度 ≤480px 视口浏览进度面板并滚动内容区
- **THEN** 两张卡片完整可见，不与固定底部导航重叠
- **AND** 内容区独立滚动、无横向溢出

#### Scenario: 无目标空态
- **WHEN** 接口返回 month.dueDays=0
- **THEN** 面板展示「还没有进行中的目标」，不渲染图表

#### Scenario: 取数失败
- **WHEN** /api/home/progress 请求失败
- **THEN** 面板展示「加载失败，请稍后重试」

#### Scenario: 打卡后回看
- **WHEN** 用户在今日 tab 打卡成功后切到进度 tab
- **THEN** 面板按最新数据渲染，当日为暖橙实格

### Requirement: 视觉约束

进度面板 SHALL 遵循 visual-theme：两张卡片均为 rounded-3xl + bg-card + border 基座；仅既有 3 色相 token；字号仅 5 级字阶。

#### Scenario: 视觉审计
- **WHEN** 检查 ProgressPage 的样式类
- **THEN** 无新色相、无第 6 种字号，卡片容器与今日面板一致
```

### 4.2 `homepage-shell` 增量（只动自己的 Scenario）

```markdown
# homepage-shell Specification（变更增量）

> 仅修改「内容卡片基座」下「查看占位面板」Scenario 的 tab 枚举（去掉"进度"与"目标"：进度由本变更承载，目标由 U8 `add-homepage-goals-tab` 承载，最终只剩「复盘/同伴」）；Requirement 正文（rounded-3xl + bg-card + border）与复盘/同伴占位要求不动（shared-contract-baseline 4.1）。进度页自身的卡片基座由新能力 `homepage-progress-tab` 的「视觉约束」Requirement 约束，不改壳的 Requirement 正文。

## Requirements

### Requirement: 内容卡片基座

（正文与既有 spec 完全一致，不得改动）

#### Scenario: 查看占位面板（修改）
- **WHEN** 用户切换到复盘/同伴 tab
- **THEN** 占位文案位于圆角卡片容器内居中展示
- **AND** 文案内容保持「××功能即将上线」不变
```

（本 delta 只包含上述修改；「移动视口无遮挡」等其余 Scenario 与 Requirement 正文均不列入、原样保留。合入时把「查看占位面板」Scenario 的 WHEN 从「进度/目标/复盘/同伴」收敛为「复盘/同伴」。与 U8 `add-homepage-goals-tab` 的同一处修改结果一致且幂等，合入先后顺序无关。）

## 5. 契约对照（`openspec/shared-contract-baseline.md`，含 v2 修订）

### 5.1 第 1 节已固化事实

| 项 | 结论 |
| --- | --- |
| 1.1 目标数据模型 | **遵循**。只读，`schema.sql` / `data.sql` 零改动 |
| 1.2 主目标口径 | **遵循**。复用同一派生查询，不新增/改写；C2 已定不变 |
| 1.3 统计口径 | **遵循**。月度数字原样复用 `StatsService`；趋势按周切片沿用同一 done 去重、含两端口径，不新增冗余字段 |
| 1.4 打卡记录 | **遵循**。只用 `findByGoalIdAndActualDateBetweenAndStatus`，不新增 Repository 方法 |
| 1.5 schema 名 | **遵循**。新名 `ProgressResponse / MonthHeatmap / MonthDay / WeekPoint` 均未占用 |
| 1.6 可空字段与类型生成 | **遵循**。无对象可空字段，故不适用 nullable 写法；全部字段标注 `requiredMode = REQUIRED`；前端只经 `gen:api` 取类型 |
| 1.7 端点命名惯例 | **遵循**。`GET /api/home/progress` |
| 1.8 运行环境事实 | **遵循**。串行验证，不并行占用 8080；无 schema 变更，仍需重启后端验证 |
| 1.9 日期与时区 | **遵循**。日期语义一律 `LocalDate`；`LocalDate.now()` 服务端时区；DATETIME 行为不变（C5） |
| 1.10 展示禁令 | **遵循**。无 streak；趋势纵轴仅完成率；漏日空格、无红/叉；文案为事实陈述 |
| `homepage-shell` 其余 Requirement | **遵循不改**。默认今日面板、目标 tab 切换、复盘/同伴占位（不发请求）、移动端布局、品牌栏、图标导航均保持现状 |

### 5.2 第 2 节待定契约

| 编号 | 归属 | 本提案处理 |
| --- | --- | --- |
| C1 目标 DTO | U8 | ✅ **已定稿（U8）**：`GoalResponse { id, title, description, miniAction, anchor, status, createdAt, archivedAt }`、`status ∈ active / archived`；本变更不返回目标信息，只读取 `id` / `createdAt` / `status` |
| C2 主目标口径 | U8 | ✅ **已定稿（C2 口径不变）**：沿用 1.2「dev-user 的 active 目标中创建最早者」；只允许 1 个 active，基线 4.2 的连带修订清单为空 |
| C3 应打卡起点 | U8 | ✅ **已定稿**：沿用 `goal.created_at.toLocalDate()`，不新增 `startDate` |
| C4 参数风格 | **U7** | ✅ **定稿**：query 整数 `weeks`（1–52，缺省/越界 8），不带 `goalId`，不用路径参数 |
| C5 时区 | 双方 | 写入本设计第 5.1 行：`LocalDate` 语义 + 服务端时区跨日边界 |
| C6 端点路径 | 双方 | `GET /api/home/progress` |
| C7 delta 拆分 | 双方 | 见 4.2：只改「查看占位面板」Scenario 的 tab 枚举，不新增/不删改任何 Requirement 正文。⚠️ U8 也会改**同一条 Scenario**（加入/保留其目标 tab）：归档必须按基线 4.3 串行，后归档方以已合入 spec 为基线改写，最终 WHEN 只剩「复盘/同伴」 |

### 5.3 第 5 节自检清单

- [x] 复用而非重定义第 1 节事实（月度数字直接调用 `StatsService`）。
- [x] 新 DTO 类名避开 1.5 全部已占名。
- [x] 无可空字段 → 1.6 写法无适用项；字段均 REQUIRED。
- [x] 本方归属 C4 已定死；C1–C3 只引用未另定。
- [x] 未改主目标口径 → 基线 4.2 的连带清单为空。
- [x] 改了 `homepage-shell`，delta 只动自己 tab 的 Scenario（4.2）。
- [x] 新端点符合 `/api/home/**`。
- [x] 日期/跨日边界符合 1.9 与 C5。
- [x] 前端类型由 `npm run gen:api` 生成，不手写字段。
- [x] 交叉评审：已与 U8 `add-homepage-goals-tab` 完成交叉评审（结论见其 design 第 10 节），四项过期假设已回填（tasks 第 10 条）。

## 6. 关键取舍

- **新端点 vs 扩展 `GET /api/home/stats`**：选新端点——今日 tab 不需要趋势与整月网格，扩展会让 `StatsResponse` 出现可空/冗余字段并波及既有契约；月度数字在服务层复用同一 `StatsService`，一致性由代码保证而非复制。
- **整月网格 vs 仅截至今天**：完整页要按日历对齐（含星期表头），必须返回整月并标注 `due`；今日 tab 迷你热力图保持"只画应打卡日"不变。
- **手写 SVG vs 图表库**：需求只有单折线 + 参考线，引库属 YAGNI；SVG 还能严格受 3 色相 / 5 字阶约束。
- **趋势不补零周**：避免把"目标尚未开始"渲染成 0%，与"不羞辱"原则一致。
- **`weeks` 参数**：C4 要求固定区间查询风格；前端固定用缺省 8，参数本身由控制器测试覆盖。
- **不做月份切换**（用户确认）：趋势已提供回看能力，月份切换会引入额外参数与前端状态。
- **公共提炼时机**：卡片基座重复 5 处、取数模式第 4 次出现，按 DRY 硬规则在本变更内提炼；行为/视觉不变。
- **TDD 边界**：后端骨架返回空 `month` + 空 `trend` 使场景用例失败；前端骨架 `return null` 使展示用例失败；`StatsService` 重载是纯搬移，不写新测试但由既有 `StatsServiceTest` 回归。

## 7. 涉及模块与风险

- **backend**：`stats` 包（Progress* 新增、StatsService 重载）；无 schema/data 变更；无新依赖。
- **frontend**：`progressApi.ts`、`ProgressPage.tsx`、`PanelCard.tsx`、`useRemoteData.ts`、`App.tsx`、`api-schema.d.ts`、`ProgressSummary/RejoinBanner/NudgeCard`（改用公共实现）。
- **风险与对策**：
  1. 重构改动既有组件 → 全部既有测试为回归网；断言"视觉类名不变"；
  2. 冒烟需历史数据 → 按 D4 临时插库、验后删记录并还原 `created_at`；冒烟前先清残留标签页与残留打卡（历史教训）；
  3. 趋势点 `n=1` 时折线不可见 → 单点用圆点渲染，测试覆盖点数而非折线；
  4. `weeks` 越界静默回退 → 由控制器/服务测试固定行为，避免 500。
- **待办**：① 已完成——与 U8 交叉评审并按其定稿 C1–C3 回填引用（tasks 第 10 条）；② U8 与本提案都会修改 shell「查看占位面板」这条 Scenario，归档时**串行**：后归档方先读已合入的 spec 再写 delta，最终 WHEN 只剩「复盘/同伴」，避免覆盖对方 tab（两方 delta 现均为「复盘/同伴」，顺序无关且幂等）。
