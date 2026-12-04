# homepage-checkin-action Specification（变更增量）

> 数据源：真实 API `POST /api/home/check-in`（本地 MySQL 8，check_in 表）。

## Purpose

一键打卡：今日焦点区内的唯一强动作主按钮 + 弱化降级入口，一次点击完成当日记录；后端保证同日重复打卡覆盖不重复计次。治"打卡成负担"：记录压到一次点击，点完即走。

## Requirements

### Requirement: 一键打卡写入

系统 SHALL 提供 `POST /api/home/check-in`（请求体 `{ downgraded: boolean }`），为主目标写入当日打卡记录（actual_date=今日、recorded_at=当前时间、status=done），并返回最新今日状态。

#### Scenario: 普通打卡

- **WHEN** 请求 `{ downgraded: false }` 且存在进行中目标、当日无记录
- **THEN** 返回 200 `{ checkedIn: true, downgraded: false }`
- **AND** check_in 新增一条当日 done 记录

### Requirement: 降级完成

系统 SHALL 支持降级打卡：`downgraded=true` 时记录 is_downgraded=true，计入完成但标记降级。

#### Scenario: 降级打卡

- **WHEN** 请求 `{ downgraded: true }`
- **THEN** 返回 200 `{ checkedIn: true, downgraded: true }`
- **AND** 当日记录 is_downgraded=true

### Requirement: 同日重复覆盖

系统 SHALL 在同日重复打卡时覆盖该日记录，不重复计次。

#### Scenario: 当日已有记录再次打卡

- **WHEN** 主目标当日已存在记录，再次请求打卡（任意 downgraded 值）
- **THEN** 更新该条记录（is_downgraded/recorded_at/status），不新增记录
- **AND** 当日记录行数保持 1

### Requirement: 无目标拒绝打卡

无进行中目标时，系统 SHALL 拒绝打卡并返回 409。

#### Scenario: 无进行中目标

- **WHEN** 请求打卡且 dev-user 无 active 目标
- **THEN** 返回 409，不写入任何记录

### Requirement: 唯一打卡主按钮

今日焦点区未完成时 SHALL 展示唯一强动作主按钮「今天完成了」，一次点击完成普通打卡并即时更新完成态。

#### Scenario: 点击主按钮

- **WHEN** 用户点击「今天完成了」
- **THEN** 发起普通打卡（downgraded=false）
- **AND** 成功后完成态更新为「今日已完成」，主按钮与降级入口消失

### Requirement: 弱化降级入口

今日焦点区 SHALL 提供视觉弱化的降级入口「今天状态不好，按最小动作完成」，点击完成降级打卡。

#### Scenario: 点击降级入口

- **WHEN** 用户点击降级入口
- **THEN** 发起降级打卡（downgraded=true）
- **AND** 成功后展示「今日已完成 · 最小动作」

#### Scenario: 视觉弱化

- **WHEN** 主按钮与降级入口同时展示
- **THEN** 降级入口为小字弱化样式，主按钮为页面唯一强动作

### Requirement: 记录中与失败反馈

打卡请求进行中 SHALL 禁用按钮并展示「记录中…」；失败 SHALL 展示「打卡失败，请重试」且可再次点击。

#### Scenario: 请求进行中

- **WHEN** 打卡请求尚未返回
- **THEN** 主按钮禁用，文案为「记录中…」

#### Scenario: 请求失败

- **WHEN** 打卡请求失败（网络错误或非 2xx）
- **THEN** 展示「打卡失败，请重试」
- **AND** 主按钮恢复可点击

### Requirement: 单一打卡动效

打卡成功后完成态 SHALL 以一次性缩放动效出现，不引入弹窗、连环动效或音效。

#### Scenario: 打卡成功瞬间

- **WHEN** 打卡成功、完成态文案出现
- **THEN** 完成态带一次性缩放动效
- **AND** 无其他弹窗或持续动画

### Requirement: 已完成不展示打卡入口

今日已完成时，焦点区 SHALL 不展示主按钮与降级入口。

#### Scenario: 已完成态查看焦点区

- **WHEN** today.checkedIn=true
- **THEN** 焦点区内不存在「今天完成了」按钮与降级入口

### Requirement: 打卡状态跨 tab 保持

打卡成功后切换 tab 再返回今日，焦点区 SHALL 仍展示已完成态（重新请求 API 取数，不依赖组件残留状态）。

#### Scenario: 打卡后切走再切回

- **WHEN** 用户打卡成功后切换到其他 tab，再切回今日
- **THEN** 焦点区重新请求 /api/home/today 并展示已完成态
- **AND** 不重新展示打卡主按钮与降级入口

### Requirement: 打卡入口适配壳布局

打卡主按钮与降级入口 SHALL 位于内容区内，在移动视口（宽度 ≤ 480px）下不被固定底部导航遮挡、可直接点击。

#### Scenario: 移动视口点击打卡

- **WHEN** 用户在移动视口打开今日面板
- **THEN** 主按钮完整可见且可点击，不与底部导航重叠