# Design: add-homepage-progress-summary

## 方案总述

查询层计算，不新增表、不存冗余字段（产品方案模块 3 数据模型约定）。后端一个统计端点 + 前端一个展示卡片，打卡成功后联动刷新。

## 1. 后端：stats 包

**端点**：`GET /api/home/stats` → 200，body 为 StatsResponse（无目标时为空统计对象，见 proposal）。

**DTO**（record，全部字段 `@Schema(requiredMode = REQUIRED)`，无 nullable 字段）：

```java
public record StatsResponse(int ratePercent, int checkedDays, int dueDays, List<DayCell> days) {
    public record DayCell(String date, boolean checkedIn) {}  // date 为 ISO yyyy-MM-dd
}
```

**StatsService 计算步骤**：
1. 主目标：`goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`——与 TodayService 完全相同的调用（第 2 次出现，按 DRY 容忍重复，不抽象）。
2. 无目标 → 返回空统计。
3. 区间起点 = max(goal.createdAt.toLocalDate(), 当月 1 日)，终点 = LocalDate.now()；dueDays = 区间天数（含两端）。
4. 一次查区间内 done 记录：CheckInRepository 新增 `findByGoalIdAndActualDateBetweenAndStatus(...)`，取 actual_date 集合（去重）。
5. checkedDays = 集合大小；ratePercent = Math.round(checkedDays * 100f / dueDays)；days = 区间逐日升序生成 DayCell。

**测试**：StatsServiceTest（Mockito 单测，覆盖：月中创建、当月 1 日前创建取交集、创建日=今天、降级计入、同日多条去重、skipped 不计、无目标空统计、四舍五入）+ StatsControllerTest（@WebMvcTest 切片，200 与 JSON 契约）。

## 2. 前端：progressApi + ProgressSummary

- `progressApi.ts`：`getStats(): Promise<StatsData>`，`StatsData = components['schemas']['StatsResponse']` 别名（禁止手写字段）；fetch 失败抛错，模式照抄 todayApi（第 2 次出现，容忍重复）。
- `ProgressSummary.tsx`：props `{ refreshKey: number }`，useEffect 依赖 refreshKey 取数。渲染：
  - dueDays=0 → 返回 null（隐藏卡片）；
  - 卡片容器沿用壳基座：rounded-3xl + bg-card + border；
  - 标题"本月完成率"（Caption 12px）+ 百分比大数字（Display 28px/600，暖棕）；
  - 迷你热力图：7 列 grid，格子为小圆角方块——已打卡 bg-primary（暖橙），未打卡用暖棕低透明度派生（空格，非红）；格数 = days.length，不补未来日；格子为装饰性元素 aria-hidden（沿用壳图标模式，数据由百分比与说明行文本承载）；
  - 说明行"已打卡 X / 应打卡 Y 天"（Caption）；
  - 失败态文案「加载失败，请稍后重试」（与焦点区一致）。
- **联动**：App 持 `statsVersion` state；`<TodayFocus onCheckedIn={() => setStatsVersion(v => v + 1)} />`；TodayFocus 在 checkIn 成功后调用可选回调 `onCheckedIn?.()`。ProgressSummary 接 refreshKey={statsVersion}。
- 字号/颜色全部走既有 token，不新增色相与字号（visual-theme 三条 Requirement 约束）。
- **壳约束**（homepage-shell）：壳不取数——取数在 ProgressSummary 内，App 仅持刷新计数器；今日面板变双卡片后内容区底部留白（pb-20）须保证不被固定导航遮挡，冒烟任务含 ≤480px 无遮挡与独立滚动验收；进度 tab 占位文案不变。

## 3. 关键取舍

- **空统计对象 vs nullable 响应**：选空对象——避免响应级 null 语义（现有 customiser 只处理属性级 $ref），前端以 dueDays=0 判隐藏，契约最简单。
- **热力图只渲染应打卡区间**：不渲染创建日前与未来日格子——两态最小实现，补签格/降级格留待后续单元（YAGNI）。
- **刷新用版本号而非全局状态库**：一个计数器足够，不引状态管理依赖。
- **TDD 边界**：后端先 RED（骨架返回空统计使断言失败）；前端先 RED（骨架组件）；类型生成属工具链动作，以生成物核对 + tsc 为证据。

## 4. 涉及模块

backend：stats 包（新）、CheckInRepository（+1 查询方法）；frontend：progressApi.ts / ProgressSummary.tsx（新）、App.tsx / TodayFocus.tsx（接线）、api-schema.d.ts（重新生成）；specs：homepage-progress-summary（新）。