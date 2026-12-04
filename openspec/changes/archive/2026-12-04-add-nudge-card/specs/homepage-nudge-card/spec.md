# homepage-nudge-card Specification（变更增量·新能力）

## Purpose

低干预提醒卡片：规则引擎基于打卡历史识别"明天高风险"，提前一天在今日面板轻推最小动作建议；无推送通道、无 AI 依赖（话术走内置模板降级态）；可一键关闭干预。

## Requirements

### Requirement: 高风险判定规则

系统 SHALL 基于打卡历史判定明天是否高风险，任一命中即高风险，样本不足不触发：R1 星期模式——某星期几漏打卡率 ≥50% 且该星期几应打卡天数 ≥2 且明天是该星期几（命中标识 `weekday:{N}`）；R2 近期低谷——最近 7 个应打卡日中漏打卡 ≥3 天（命中标识 `recent_low`）。漏打卡 = 应打卡日无 status=done 记录；应打卡日 = 目标创建日至今天。R1 优先于 R2。

#### Scenario: 星期模式命中

- **WHEN** 目标创建日以来每周四应打卡 3 天、漏 2 天，且明天是周四
- **THEN** 判定高风险，ruleHit=`weekday:THURSDAY`

#### Scenario: 样本不足不触发

- **WHEN** 明天对应的星期几应打卡天数仅 1 天且漏 1 天
- **THEN** R1 不命中

#### Scenario: 近期低谷命中

- **WHEN** 最近 7 个应打卡日中漏打卡 3 天
- **THEN** 判定高风险，ruleHit=`recent_low`

#### Scenario: 两规则均不命中

- **WHEN** 历史漏打卡分散且最近 7 日漏打卡仅 1 天
- **THEN** 判定非高风险，不生成 Nudge

### Requirement: 干预端点与当天去重

系统 SHALL 提供 `GET /api/home/nudge`，返回 `{ enabled, nudge: { content, ruleHit } | null }`。命中时生成 Nudge 记录（type=high_risk_alert、status=pending、triggered_at=当前时间）并返回；当天已有未 dismissed 的记录时直接返回该记录，不重复生成；当天记录为 dismissed 时返回 nudge=null；GET 时 pending 记录置为 shown。

#### Scenario: 首次命中生成并返回

- **WHEN** 当天无 Nudge 记录且规则命中
- **THEN** 返回 nudge.content 与 ruleHit，并落库一条 status=pending 后置 shown 的记录

#### Scenario: 当天不重复生成

- **WHEN** 当天已存在未 dismissed 的 Nudge 记录
- **THEN** 返回该记录，不新增记录

#### Scenario: 当天已关闭本次提醒

- **WHEN** 当天 Nudge 记录 status=dismissed
- **THEN** 返回 nudge=null

#### Scenario: 无进行中目标

- **WHEN** dev-user 无 active 目标
- **THEN** 返回 200，`{enabled:true, nudge:null}`

### Requirement: 干预文案

文案 SHALL 由后端按内置模板拼装（降级态，不依赖 AI）：命中 R1 为「明天是{周几}，你通常容易漏——明天只做最小版就好：{mini_action}」，命中 R2 为「最近节奏有点低谷——明天只做最小版就好：{mini_action}」；goal.mini_action 为空时省略该片段。文案为事实陈述加最小动作建议，不出现鸡汤、催促、羞辱或连续天数字样。

#### Scenario: 含最小动作

- **WHEN** 命中 R2 且目标 mini_action 为「背 5 个单词」
- **THEN** content 为「最近节奏有点低谷——明天只做最小版就好：背 5 个单词」

#### Scenario: 最小动作为空

- **WHEN** 命中 R2 且目标 mini_action 为空
- **THEN** content 为「最近节奏有点低谷——明天只做最小版就好」

### Requirement: 一键关闭干预

系统 SHALL 提供 `PUT /api/home/nudge/settings`，body 为 `{"enabled": boolean}`，更新 user_settings 单行开关（默认 true）。enabled=false 时 `GET /api/home/nudge` 返回 `{enabled:false, nudge:null}`，不生成新 Nudge 且已 pending 的不再展示。

#### Scenario: 关闭干预

- **WHEN** 用户关闭干预开关后再次请求 GET /api/home/nudge
- **THEN** 返回 `{enabled:false, nudge:null}`，且不新增 Nudge 记录

#### Scenario: 开关恢复

- **WHEN** 开关被重新设为 true 且规则命中
- **THEN** 恢复生成并返回 Nudge

### Requirement: 关闭本次提醒

系统 SHALL 提供 `PUT /api/home/nudge/dismiss`，把当天 Nudge 记录置为 dismissed；此后当天 GET 返回 nudge=null，不影响历史记录与其他日期。

#### Scenario: 关闭本次

- **WHEN** 用户点击「知道了」
- **THEN** 当天记录 status 变为 dismissed，当天不再展示该卡片

### Requirement: 干预卡片展示

今日面板 SHALL 在今日焦点区下方展示干预卡片（顺序：断签横幅 → 焦点区 → 干预卡片 → 进度卡片）：主文案为 content，次要行「提前一天，轻推一下」，动作「知道了」与「不再提醒」。nudge=null、enabled=false 或取数失败时不渲染卡片且不显示错误文案；卡片遵循 visual-theme 与壳基座（rounded-3xl + bg-card + border，仅既有 3 色相，字号仅 5 级字阶）。

#### Scenario: 命中展示

- **WHEN** GET /api/home/nudge 返回 nudge 非空
- **THEN** 焦点区下方展示卡片，主文案为 content，含「知道了」与「不再提醒」

#### Scenario: 无提醒或取数失败

- **WHEN** nudge=null、enabled=false 或请求失败
- **THEN** 今日面板不渲染干预卡片，不出现错误提示

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口滚动浏览今日面板
- **THEN** 断签横幅、焦点区、干预卡片与进度卡片完整可见，不被固定底部导航遮挡

#### Scenario: 打卡后联动刷新

- **WHEN** 用户在今日焦点区打卡成功
- **THEN** 干预卡片随 statsVersion 重新取数（不改变当天已生成记录的展示语义）
