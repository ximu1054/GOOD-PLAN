# homepage-progress-summary Specification（变更增量）

> 本增量修改两条 Requirement：「完成率与热力图展示」「视觉约束」。
> 合入时以本文件对应 Requirement 全文替换 `openspec/specs/homepage-progress-summary/spec.md` 中的同名 Requirement。
> 其余 Requirement（统计端点与月度口径、已打卡判定口径、块级四态与无目标隐藏、打卡后联动刷新）不改动；后端 `GET /api/home/stats` 的 `dueDays / ratePercent / days` 口径**完全不变**（共享契约基线 C3），本次只改前端展示分档。

## Requirements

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

### Requirement: 视觉约束

进度卡片 SHALL 遵循 visual-theme v2：卡片基座（`rounded-card` + `bg-card` + `border-hairline` + `shadow-card`）、仅 v2 色板 token、字号仅七级字阶（达档时百分比用 `text-metric`，未达档的状态行用 `text-card-title`，标题与说明行用 `text-label-sm`）、格子用 `rounded-cell`。

#### Scenario: 视觉审计

- **WHEN** 检查 ProgressSummary 的样式类
- **THEN** 无 v2 色板之外的色相、无第 8 种字号，卡片容器与焦点区基座一致
