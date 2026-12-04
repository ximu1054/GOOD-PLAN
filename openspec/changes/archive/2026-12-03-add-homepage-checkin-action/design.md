# Design: add-homepage-checkin-action

## 方案概述

在第 2 单元固化的数据层上加写入链路：后端一个 POST 端点（覆盖语义），前端焦点区内加唯一主按钮 + 弱化降级入口。**今日状态仍由 TodayFocus 组件自治**（按钮就在焦点区内，成功后原地更新 state），不提升到 App——第 5 单元归队横幅需要跨组件共享时再提升（届时是真实需求）。

## 后端

### 端点与写入语义

`POST /api/home/check-in`，请求体 `{ "downgraded": boolean }` → `CheckInController` → `CheckInService`：

1. 主目标 = `GoalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user","active")`（沿用第 2 单元口径；该查询第 2 次出现，按 DRY 容忍重复，不提前抽象）；无 → 抛 `ResponseStatusException(CONFLICT)`（409）。
2. 查当日记录：`CheckInRepository.findByGoalIdAndActualDate(goalId, LocalDate.now())`（**新增方法**，不限 status——覆盖语义要找到任何当日记录）。
3. 存在 → 更新该记录（is_downgraded=请求值、recorded_at=now、status=done）；不存在 → 新建。**同日重复打卡覆盖不重复计次**，单用户本地场景无并发，不加数据库唯一约束（表结构不动）。
4. 响应复用 `TodayResponse.TodayView(true, downgraded)`，前端直接消费。

### 文件结构

```
backend/src/main/java/com/kuajing/backend/checkin/
  CheckInService.java  CheckInController.java  CheckInRequest.java（record）
  CheckInRepository.java（增 findByGoalIdAndActualDate）
backend/src/test/java/com/kuajing/backend/checkin/
  CheckInServiceTest.java  CheckInControllerTest.java
```

### 后端测试策略

沿用 Mockito + @WebMvcTest 风格，不依赖数据库：

- `CheckInServiceTest`：新记录字段正确（goalId/actualDate/status/is_downgraded）；降级标记传递；当日已有记录 → 更新同一条（verify save 携带原 id）不新建；无目标 → 409 异常。
- `CheckInControllerTest`：POST JSON → 200 + `{checkedIn:true,downgraded:false/true}`；service 抛 409 → 响应 409。
- 真实 MySQL 覆盖语义由运行验证任务证明（curl 两次 POST + 查库行数=1）。

## 前端

### 数据模块

`todayApi.ts` 增加：

```ts
export async function checkIn(downgraded: boolean): Promise<TodayData['today']>
// POST /api/home/check-in，JSON body { downgraded }，非 2xx 抛错
```

### TodayFocus 扩展（不新建组件）

- 新增 state：`submitting`（记录中）、`checkInFailed`（失败）。
- 未完成且非记录中：主按钮「今天完成了」（shadcn Button，`w-full h-12`，全页唯一强动作）+ 降级入口「今天状态不好，按最小动作完成」（`variant="ghost"` 小字弱化）。
- 点击 → `checkIn(false/true)` → 成功 `setData({ ...data, today: result })`；失败 `checkInFailed=true`，按钮恢复可点。
- 记录中：主按钮禁用、文案「记录中…」。
- 已完成：主按钮与降级入口不渲染；完成态文案带**一次性缩放动效**。
- 动效实现：index.css 加一个 `@keyframes pop`（scale 0.9→1），完成态 `<p>` 用 Tailwind 任意值类 `animate-[pop_300ms_ease-out]`；不引入动画库。测试断言类名存在，视觉效果由运行验证核对。

### 测试策略

- `todayApi.test.ts` 增 checkIn 用例（stub fetch：URL/方法/body 正确、解析响应、非 2xx 抛错）。
- `TodayFocus.test.tsx` 增用例（vi.mock checkIn）：主按钮点击调 `checkIn(false)` 且完成态更新、按钮消失；降级入口调 `checkIn(true)` 显示最小动作标记；记录中禁用；失败文案可重试；已完成无打卡入口；完成态带动效类。
- 既有展示用例不动（完成态文案契约未变）。

## 取舍

- **状态提升 vs 组件自治**：按钮在焦点区内，自治最简；跨组件共享是第 5 单元的真实需求，不提前做（YAGNI）。
- **覆盖语义在服务层 vs 数据库唯一约束**：单用户无并发，服务层 find-then-update 足够；加唯一约束需改已运行的表结构，收益为零。
- **补签不做**：需要日期选择 UI，超出"一键打卡+降级"单元边界，后续单独提案（已在 proposal 标注，待用户确认）。
- **动效**：一个 keyframe 为止，不装动画库、不做成功弹窗。