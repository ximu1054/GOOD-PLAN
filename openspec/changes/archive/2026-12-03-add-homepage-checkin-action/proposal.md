# Proposal: add-homepage-checkin-action

## Why

首页 8 单元的第 3 个：一键打卡是「归队」的核心动作（报告模块 2「15 秒极简打卡」）。当前今日焦点区只有展示，没有任何完成入口——用户看到"今天还没完成"却无处可点。

第 2 单元已固化 goal/check_in 两表、主目标选取口径与今日状态查询，本单元在其上补**写入端点 + 唯一强动作按钮**，让"记录"压到一次点击。

## What Changes

- **后端（backend/）**：
  - 新端点 `POST /api/home/check-in`，请求体 `{ downgraded: boolean }`：
    - 为主目标（dev-user 最早 active，沿用第 2 单元口径）写入当日 CheckIn（actual_date=今日、recorded_at=当前时间、status=done、is_downgraded 取请求值）；
    - **同日重复打卡覆盖该日记录，不重复计次**（报告验收口径）；
    - 无进行中目标返回 409；
    - 响应返回最新今日状态 `{ checkedIn, downgraded }`。
- **前端（frontend/src/）**：
  - `todayApi.ts` 增加 `checkIn(downgraded)` 函数（POST，非 2xx 抛错）。
  - 今日焦点区未完成时展示：**唯一打卡主按钮**「今天完成了」+ **弱化降级入口**「今天状态不好，按最小动作完成」；
  - 点击主按钮 → 普通打卡；点击降级入口 → 降级打卡；成功后完成态即时更新（含一次性缩放动效），主按钮与降级入口消失；
  - 记录中按钮禁用（「记录中…」）；失败展示「打卡失败，请重试」并可再次点击；
  - 已完成态下不展示任何打卡入口；打卡后切 tab 再切回，完成态由重新取数保证不丢；
  - 打卡入口位于内容区，移动视口下不被固定底部导航遮挡（对齐 homepage-shell 布局约束）。
- **规格落盘**：新能力 spec 随本变更写入 `specs/homepage-checkin-action/spec.md`（变更目录内）。

## Impact

- 影响代码：`backend/`（CheckInService/CheckInController + 测试；CheckInRepository 增一个查询方法）、`frontend/src/`（todayApi / TodayFocus 及测试）。表结构不变、无新表。
- 影响 specs：新增能力 `homepage-checkin-action`（归档时合入）；归档时同步修订两处既有规格避免矛盾：① `homepage-today-focus` 的"不含打卡动作"Requirement 被本能力取代；② `homepage-shell` Purpose 中"纯静态壳，不调用任何 API"澄清为"壳自身（导航与布局）不取数，挂载的功能单元自行取数"（第 2 单元起今日面板已挂载取数组件）。
- 破坏性变更：无。
- 明确不做（YAGNI）：
  - **补签过去日期**（报告模块 2 含补签，但本单元范围=一键打卡+降级；补签需要日期选择 UI，建议后续单独提案）；
  - 热力图当日格点亮（第 4 单元）；
  - 打卡成功弹窗/连环动效/音效（单一动效为止）；
  - 已完成后的重复打卡 UI 入口（覆盖语义由 API 层保证，测试覆盖）；
  - 乐观更新与离线队列（失败文案兜底为止）。