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
- **AND** 已打卡日为暖橙实格、应打卡未打卡为空格（浅色底、与今日 tab 迷你热力图一致）、due=false 的日期无可视图格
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
