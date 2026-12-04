# homepage-progress-summary Specification

## Purpose

首页进度摘要：当月完成率 + 迷你热力图（已打卡 / 补签 / 未打卡三态），用“完成 X%”替代 streak，让漏一天可见但不致命；打卡成功后当日格点亮。

## Requirements

### Requirement: 统计端点与月度口径

系统 SHALL 提供 `GET /api/home/stats`，返回 `{ ratePercent, checkedDays, dueDays, days: [{ date, checkedIn, backfilled }] }`。主目标选取沿用 homepage-today-focus 口径（dev-user 的 active 目标中创建最早者）；应打卡区间 = max(目标创建日, 当月 1 日) 至今天（含两端），dueDays 为区间天数，days 逐日升序；ratePercent = round(checkedDays × 100 / dueDays)。`backfilled` 为该日记录 `recorded_at` 日期晚于 `actual_date`（不新增字段）；补签日同样计入 checkedDays。不新增表，查询层计算。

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

首页今日 tab SHALL 在今日焦点区下方展示进度卡片，按本月已过天数分两档表述，避免小分母百分比造成月初大字跳动：

- `dueDays >= 7`：标题「本月完成率」+ 百分比 `text-metric` 大数字 + 格子 + 说明行「{dueDays} 天里完成 {checkedDays} 天」。
- `dueDays < 7`：不渲染百分比大数字与「本月完成率」标题，改渲染状态行「本月已打卡 {checkedDays} 天」（`text-card-title text-ink`）+ 格子 + 说明行「本月第 {dueDays} 天」（`text-label-sm text-muted`）。

格子为 7 列胶囊格，**格数 = days.length = 本月已过天数（1–31 格）**（后端 `days` 从 `max(创建日, 当月1日)` 生成到 today，不含未来日）。格子外观：已打卡 `bg-ink` 实格，补签同为 `bg-ink` 实格并在右上角带一个 `bg-on-ink` 圆点，未打卡 `bg-pill` 浅灰格（非红色、无叉号）；今日格额外加 `ring-2 ring-today-ring`。前端 SHALL NOT 渲染未来格分支（含虚线描边透明格），因该数据永不存在。

#### Scenario: 达阈值正常展示

- **WHEN** 统计返回 dueDays>=7
- **THEN** 卡片展示「本月完成率」+ `ratePercent`% 大数字与 days.length 个格子，说明行为「{dueDays} 天里完成 {checkedDays} 天」
- **AND** 不再并列出现「本月第 N 天」

#### Scenario: 月初分档

- **WHEN** dueDays=1（当月 1 日创建目标或首次打开）
- **THEN** 展示「本月已打卡 0 天」或「本月已打卡 1 天」与「本月第 1 天」
- **AND** 页面不出现百分比大数字，也不因当天完成与否而从 0% 跳到 100%

#### Scenario: 今天创建的目标

- **WHEN** 目标于今天创建，用户尚未打卡
- **THEN** dueDays=1，卡片走低档表述且整卡不因分母为 1 而隐藏（dueDays=0 才隐藏，见「块级四态与无目标隐藏」）

#### Scenario: 断签不羞辱

- **WHEN** 区间内存在未打卡日
- **THEN** 该日为空格，不出现红色/叉号/连续天数数字

#### Scenario: 补签格区分

- **WHEN** 某已打卡日由补签写入（backfilled=true）
- **THEN** 该格与当天打卡同为 `bg-ink` 实格，但右上角带一个 `bg-on-ink` 圆点，二者可区分
- **AND** 与进度页月历对同一事实给出同一种说法

#### Scenario: 无未来格

- **WHEN** 检查首页热力图任意格子
- **THEN** 不存在 `date > today` 的格，也不存在为其服务的虚线描边样式类

### Requirement: 块级四态与无目标隐藏

进度卡片 SHALL 按四态渲染：首屏加载 → 骨架块；失败 → 「加载失败，请稍后重试」+「重试」按钮；dueDays=0 → 整卡不渲染；成功 → 百分比与格子。重试只重取本卡，不影响页面其他块。

#### Scenario: 首屏加载

- **WHEN** 请求已发出且首次尚未返回
- **THEN** 卡片位置展示骨架块，不展示百分比与格子

#### Scenario: 无目标

- **WHEN** 统计返回 dueDays=0
- **THEN** 首页不渲染进度卡片

#### Scenario: 取数失败

- **WHEN** `/api/home/stats` 请求失败
- **THEN** 卡片位置展示「加载失败，请稍后重试」与「重试」按钮
- **AND** 请求中按钮变「重试中…」并禁用

#### Scenario: 重试成功

- **WHEN** 用户点「重试」且本次请求成功
- **THEN** 失败块消失，百分比与格子出现

### Requirement: 打卡后联动刷新

打卡成功后系统 SHALL 重新取数，使热力图当日格点亮且完成率更新，无需手动刷新页面。

#### Scenario: 打卡点亮当日格

- **WHEN** 用户在今日焦点区打卡成功
- **THEN** 进度卡片重新取数，当日格变 `bg-ink`，checkedDays 与 ratePercent 更新

### Requirement: 视觉约束

进度卡片 SHALL 遵循 visual-theme v2：卡片基座（`rounded-card` + `bg-card` + `border-hairline` + `shadow-card`）、仅 v2 色板 token、字号仅七级字阶（达档时百分比用 `text-metric`，未达档的状态行用 `text-card-title`，标题与说明行用 `text-label-sm`）、格子用 `rounded-cell`。

#### Scenario: 视觉审计

- **WHEN** 检查 ProgressSummary 的样式类
- **THEN** 无 v2 色板之外的色相、无第 8 种字号，卡片容器与焦点区基座一致
