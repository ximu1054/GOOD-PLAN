# Design: add-rejoin-banner

## 方案总述

查询层判定断签 + 展示横幅 + 滚动引导归队。零持久化、零状态转换：goal 保持 active，打卡即归队，横幅随数据自动消失。

## 1. 后端：rejoin 包

**端点**：`GET /api/home/rejoin` → 200，body 为 RejoinResponse。

**DTO**：

```java
public record RejoinResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean broken,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int missedDays,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String lastCheckInDate) {}
```

lastCheckInDate 为 ISO yyyy-MM-dd 或 null——字符串可空字段，springdoc 原生支持（GoalView.anchor 先例），无需 customiser 介入。

**RejoinService.getRejoin(LocalDate today) 计算步骤**（`getRejoin()` 无参重载传 `LocalDate.now()`，同 StatsService 可测性先例，第 2 次出现容忍重复）：
1. 主目标：调用 `goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`——与 TodayService/StatsService 共用同一 repository 派生方法（同一实现，非重复代码，无需抽象）。
2. 无目标 → `{broken:false, missedDays:0, lastCheckInDate:null}`。
3. 最近一次 done：CheckInRepository 新增 `findFirstByGoalIdAndStatusOrderByActualDateDesc(Long goalId, String status)`。
4. missedDays：无 done 记录 → days(创建日, today)（含两端，若创建日在未来则 0）；有 done → days(lastDone+1, today)（lastDone 为今天则 0）。
5. broken = missedDays >= 2；lastCheckInDate = done 记录的 actualDate.toString() 或 null。

**测试**：RejoinServiceTest（Mockito，固定 today=2026-12-15：连漏 2 天 broken、漏 1 天不 broken、今天打过卡不 broken、无 done 从创建日数起、无目标、lastCheckInDate 取值与 null、missedDays 数值）+ RejoinControllerTest（@WebMvcTest 契约含 lastCheckInDate 为 null）。

## 2. 前端：rejoinApi + RejoinBanner

- `rejoinApi.ts`：`getRejoin(): Promise<RejoinData>`，`RejoinData = components['schemas']['RejoinResponse']`；fetch 模式照抄 todayApi/progressApi（第 3 次出现——getToday/getStats/getRejoin 三个函数结构相同但路径与类型不同，语义上是三个独立 API 函数，不强行合并）。
- `RejoinBanner.tsx`：props `{ refreshKey: number; onRejoin: () => void }`。useEffect 依赖 refreshKey 取数：
  - broken=false 或取数失败 → 返回 null（静默降级，无错误文案）；
  - broken=true → 渲染横幅卡片（rounded-3xl + bg-card + border，焦点区上方）：
    - 主文案「断签不清零，进度都还在」（16px/600）；
    - 副文案「已断签 {missedDays} 天 · 随时归队」（12px，暖棕弱化）；
    - 按钮「一键归队」（Button 组件，复用既有样式）→ onClick 调 onRejoin。
  - 断签天数说明是事实陈述，非羞辱文案；不出现"连续/streak/失败"字样。
- **App 接线**：焦点区容器加 ref（`focusRef`）；`onRejoin={() => focusRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}`；RejoinBanner 传 `refreshKey={statsVersion}`（与 ProgressSummary 共用同一计数器，打卡回调里一起刷新）；布局为 RejoinBanner 在上、TodayFocus 在下、ProgressSummary 再下（space-y-4 容器内）。

- 字号/颜色全部走既有 token，不新增色相与字号（visual-theme 三条 Requirement 约束）。
- **壳约束**（homepage-shell）：壳不取数——取数在 RejoinBanner 内，App 仅持 ref 与刷新计数器；今日面板变三卡片后内容区必然溢出，底部留白（pb-20）须保证滚动浏览时三卡片均不被固定导航遮挡，冒烟任务含壳层验收；进度 tab 占位文案不变；横幅与焦点区同在 main 滚动容器内，scrollIntoView 滚动该容器。

## 3. 关键取舍

- **查询层判定 vs goal 状态转换**：选查询层——引入 broken 状态需修订 U2 主目标口径（broken 目标会从今日焦点消失）并新增状态转换写路径，违背最小变更；"断签不清零"由数据无损天然保证。
- **横幅失败静默 vs 错误文案**：选静默——横幅是增强干预组件，显示错误反而制造焦虑，主面板已有兜底。
- **归队=滚动引导 vs 直接弹打卡**：选滚动——焦点区已有完整打卡交互，弹层重复；跨 tab 状态保持已由壳 spec 保证。
- **TDD 边界**：后端先 RED（骨架返回 broken=false 使口径用例失败）；前端先 RED（骨架组件返回 null）；类型生成以生成物核对为证据。

## 4. 涉及模块

backend：rejoin 包（新）、CheckInRepository（+1 查询方法）；frontend：rejoinApi.ts / RejoinBanner.tsx（新）、App.tsx（ref + 接线）、api-schema.d.ts（重新生成）；specs：homepage-rejoin-banner（新）。