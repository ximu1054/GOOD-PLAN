# homepage-today-focus Specification（变更增量）

> 数据源：真实 API `GET /api/home/today`（本地 MySQL 8，种子数据由 SQL 脚本插入）。

## Purpose

今日焦点区：后端提供主目标与今日打卡状态的只读查询，前端展示一句话问句「今天完成了吗？」+ 主目标名称 + 锚点提示 + 今日完成态 + 无目标引导。不含打卡写入（属 homepage-checkin-action 单元）。

## Requirements

### Requirement: 查询端点返回主目标与今日状态

系统 SHALL 提供 `GET /api/home/today`，返回 `{ goal: { title, anchor } | null, today: { checkedIn, downgraded } }`。

#### Scenario: 存在进行中目标

- **WHEN** 请求端点且 dev-user 存在进行中目标
- **THEN** 返回 200，`goal` 含主目标的 title 与 anchor，`today` 反映当日打卡状态

#### Scenario: 无进行中目标

- **WHEN** 请求端点且 dev-user 无进行中目标
- **THEN** 返回 200，`goal` 为 null，`today.checkedIn` 与 `today.downgraded` 均为 false

### Requirement: 主目标选取口径

系统 SHALL 以 dev-user 的进行中（active）目标里创建时间最早者作为主目标。

#### Scenario: 多个进行中目标

- **WHEN** dev-user 存在多个 active 目标
- **THEN** 返回 created_at 最早的一个

### Requirement: 今日状态口径

系统 SHALL 以主目标当日（服务器本地日期）status=done 的打卡记录判定完成态；降级取该记录 is_downgraded。

#### Scenario: 今日无打卡记录

- **WHEN** 主目标当日无 done 记录
- **THEN** checkedIn=false、downgraded=false

#### Scenario: 今日已完成

- **WHEN** 主目标当日存在 done 且非降级记录
- **THEN** checkedIn=true、downgraded=false

#### Scenario: 今日降级完成

- **WHEN** 主目标当日存在 done 且 is_downgraded=true 的记录
- **THEN** checkedIn=true、downgraded=true

#### Scenario: skipped 记录不计入

- **WHEN** 主目标当日仅有 status=skipped 记录
- **THEN** checkedIn=false

### Requirement: 表结构与种子数据脚本

系统 SHALL 通过 schema.sql 建立 goal / check_in 两表（按产品方案数据模型），data.sql 幂等插入 dev-user 的种子目标（每天背单词 / 锚点：吃完早饭），不插入打卡记录。

#### Scenario: 首次启动

- **WHEN** 应用连接空库首次启动
- **THEN** 两表建立，种子目标存在，端点返回该目标且今日未完成

#### Scenario: 重复启动

- **WHEN** 应用再次启动
- **THEN** 脚本不报错、不重复插入种子数据

### Requirement: 展示问句与主目标名称

焦点区 SHALL 展示问句「今天完成了吗？」与主目标名称，不展示任何连续天数（streak）。

#### Scenario: 有进行中目标

- **WHEN** 用户打开今日面板且存在进行中目标
- **THEN** 展示问句与主目标名称
- **AND** 页面不出现 streak/连续天数数字

### Requirement: 锚点提示按有无展示

焦点区 SHALL 在目标锚点非空时展示「锚点：{anchor}」，为空时不展示该区域。

#### Scenario: 目标绑定锚点

- **WHEN** 主目标锚点非空（如「吃完早饭」）
- **THEN** 展示「锚点：吃完早饭」

#### Scenario: 目标未绑定锚点

- **WHEN** 主目标锚点为空
- **THEN** 不展示锚点提示区域

### Requirement: 今日完成态展示

焦点区 SHALL 区分展示三种今日完成态。

#### Scenario: 今日未打卡

- **WHEN** today.checkedIn=false
- **THEN** 展示「今天还没完成」

#### Scenario: 今日已完成

- **WHEN** today.checkedIn=true 且 downgraded=false
- **THEN** 展示「今日已完成」

#### Scenario: 今日降级完成

- **WHEN** today.checkedIn=true 且 downgraded=true
- **THEN** 展示「今日已完成 · 最小动作」

### Requirement: 无目标引导

无进行中目标时，焦点区 SHALL 展示引导文案与「去定个目标」入口，点击切换到目标 tab。

#### Scenario: 无进行中目标

- **WHEN** 用户打开今日面板且 goal 为 null
- **THEN** 展示引导文案与「去定个目标」按钮
- **AND** 不展示问句/目标名/完成态

#### Scenario: 点击去定个目标

- **WHEN** 用户点击「去定个目标」
- **THEN** 切换到目标 tab，底部导航「目标」变为选中态

### Requirement: 加载失败提示

请求失败时，焦点区 SHALL 展示失败文案，不白屏、不展示过期数据。

#### Scenario: 后端不可用

- **WHEN** /api/home/today 请求失败（网络错误或非 2xx）
- **THEN** 展示「加载失败，请稍后重试」

### Requirement: 不含打卡动作

焦点区 SHALL 不包含打卡按钮或任何打卡动作入口（属后续 checkin-action 单元）。

#### Scenario: 查看今日面板

- **WHEN** 用户查看今日焦点区
- **THEN** 区域内不存在打卡主按钮或降级完成入口