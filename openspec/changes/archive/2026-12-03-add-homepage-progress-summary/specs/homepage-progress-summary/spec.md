# homepage-progress-summary Specification（变更增量·新能力）

## Purpose

首页进度摘要：当月完成率 + 迷你热力图（两态），用"完成 X%"替代 streak，让漏一天可见但不致命；打卡成功后当日格点亮。

## Requirements

### Requirement: 统计端点与月度口径

系统 SHALL 提供 `GET /api/home/stats`，返回 `{ ratePercent, checkedDays, dueDays, days: [{ date, checkedIn }] }`。主目标选取沿用 homepage-today-focus 口径（dev-user 的 active 目标中创建最早者）；应打卡区间 = max(目标创建日, 当月 1 日) 至今天（含两端），dueDays 为区间天数，days 逐日升序；ratePercent = round(checkedDays × 100 / dueDays)。不新增表，查询层计算。

#### Scenario: 月中创建的目标

- **WHEN** 主目标创建于当月 10 日，今天 15 日，区间内 4 天有 done 记录
- **THEN** dueDays=6、checkedDays=4、ratePercent=67，days 含 10–15 日共 6 格

#### Scenario: 上月创建的目标

- **WHEN** 主目标创建于上月，今天为当月 15 日
- **THEN** 区间起点为当月 1 日，dueDays=15（不追溯上月）

#### Scenario: 今天创建的目标

- **WHEN** 主目标创建日为今天且无打卡
- **THEN** dueDays=1、checkedDays=0、ratePercent=0，days 仅今天 1 格

#### Scenario: 无进行中目标

- **WHEN** dev-user 无 active 目标
- **THEN** 返回 200，`{ratePercent:0, checkedDays:0, dueDays:0, days:[]}`

### Requirement: 已打卡判定口径

系统 SHALL 以区间内 status=done 的记录按 actual_date 去重统计已打卡天数；降级记录计入；skipped 记录不计入；不展示任何连续天数（streak）。

#### Scenario: 降级计入

- **WHEN** 某日仅有 is_downgraded=true 的 done 记录
- **THEN** 该日 checkedIn=true 且计入 checkedDays

#### Scenario: 同日多条去重

- **WHEN** 某日存在多条 done 记录
- **THEN** 该日只计 1 天

#### Scenario: skipped 不计入

- **WHEN** 某日仅有 status=skipped 记录
- **THEN** 该日 checkedIn=false

### Requirement: 完成率与热力图展示

首页今日 tab SHALL 在今日焦点区下方展示进度卡片：标题"本月完成率"、百分比大数字、7 列迷你热力图（格数 = days.length）、说明行"已打卡 X / 应打卡 Y 天"。格子两态：已打卡为暖橙实格，未打卡为空格（低透明度派生色，非红色）；不渲染创建日前与未来日格子。

#### Scenario: 正常展示

- **WHEN** 统计返回 dueDays>0
- **THEN** 卡片展示百分比与 days.length 个格子，已打卡格为暖橙、未打卡格为空格

#### Scenario: 断签不羞辱

- **WHEN** 区间内存在未打卡日
- **THEN** 该日为空格，不出现红色/叉号/连续天数数字

### Requirement: 无目标隐藏与失败兜底

统计 dueDays=0 时前端 SHALL 隐藏进度卡片；取数失败时 SHALL 展示「加载失败，请稍后重试」。

#### Scenario: 无目标

- **WHEN** 统计返回 dueDays=0
- **THEN** 首页不渲染进度卡片

#### Scenario: 取数失败

- **WHEN** /api/home/stats 请求失败
- **THEN** 卡片位置展示「加载失败，请稍后重试」

### Requirement: 打卡后联动刷新

打卡成功后系统 SHALL 重新取数，使热力图当日格点亮且完成率更新，无需手动刷新页面。

#### Scenario: 打卡点亮当日格

- **WHEN** 用户在今日焦点区打卡成功
- **THEN** 进度卡片重新取数，当日格变暖橙，checkedDays 与 ratePercent 更新

### Requirement: 视觉约束

进度卡片 SHALL 遵循 visual-theme：圆角卡片基座（rounded-3xl + bg-card + border）、仅既有 3 色相 token、字号仅 5 级字阶（百分比用 Display 28px/600，标题与说明用 Caption 12px）。

#### Scenario: 视觉审计

- **WHEN** 检查 ProgressSummary 的样式类
- **THEN** 无新色相、无第 6 种字号，卡片容器与焦点区基座一致