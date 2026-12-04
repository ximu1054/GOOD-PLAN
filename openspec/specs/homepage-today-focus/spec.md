# homepage-today-focus Specification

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

焦点区 SHALL 在未完成态展示问句「今天完成了吗？」与主目标名称，不展示任何连续天数（streak）。完成态不再展示问句（避免与「今日已完成」并列）。

#### Scenario: 有进行中目标且未打卡

- **WHEN** 用户打开今日面板且存在进行中目标、today.checkedIn=false
- **THEN** 展示问句与主目标名称
- **AND** 页面不出现 streak/连续天数数字

#### Scenario: 有进行中目标且已打卡

- **WHEN** today.checkedIn=true
- **THEN** 展示主目标名称，不展示问句

### Requirement: 锚点提示按有无展示

焦点区 SHALL 在目标锚点非空时展示「锚点：{anchor}」，为空时不展示该区域。

#### Scenario: 目标绑定锚点

- **WHEN** 主目标锚点非空（如「吃完早饭」）
- **THEN** 展示「锚点：吃完早饭」

#### Scenario: 目标未绑定锚点

- **WHEN** 主目标锚点为空
- **THEN** 不展示锚点提示区域

### Requirement: 今日完成态展示

焦点区 SHALL 区分展示三种今日完成态，且同一状态只用一处表述：完成态不并列展示问句与状态徽章。

#### Scenario: 今日未打卡

- **WHEN** today.checkedIn=false
- **THEN** 展示问句「今天完成了吗？」与打卡动作区
- **AND** 不展示独立的「今天还没完成」状态文案行（状态由问句与可用动作表达，不重复一次）

#### Scenario: 今日已完成

- **WHEN** today.checkedIn=true 且 downgraded=false
- **THEN** 展示「今日已完成」
- **AND** 不展示问句「今天完成了吗？」，也不展示「已完成」徽章

#### Scenario: 今日降级完成

- **WHEN** today.checkedIn=true 且 downgraded=true
- **THEN** 展示「今日已完成 · 最小动作」
- **AND** 同样不展示问句与徽章

### Requirement: 无目标引导

无进行中目标时，焦点区 SHALL 先展示一句产品定位说明「归队：把一件事变成每天的小动作。」（`text-card-title text-ink`，不超过 20 字），再展示定稿引导句「还没有进行中的目标，先创建一个小到不可能失败的目标吧。」与「去创建目标」入口，点击切换到目标 tab；「创建」为该动作的唯一用词。定位说明只陈述产品是什么，SHALL 不含催促、羞辱或鸡汤措辞，不引入新的取数请求。

#### Scenario: 无进行中目标

- **WHEN** 用户打开今日面板且 goal 为 null
- **THEN** 依次展示定位说明、引导句与「去创建目标」按钮
- **AND** 不展示问句/目标名/完成态

#### Scenario: 首次打开不面对大片空白

- **WHEN** 新用户首次打开应用（无目标）
- **THEN** 焦点卡内至少有两行文字说明"这是什么"与"下一步做什么"
- **AND** 定位说明位于引导句之前

#### Scenario: 点击去创建目标

- **WHEN** 用户点击「去创建目标」
- **THEN** 切换到目标 tab，底部导航「目标」变为选中态

### Requirement: 块级四态

焦点区 SHALL 按四态渲染，整块位于 `PanelCard` 卡片基座内：首屏加载 → 骨架块；失败 → 一句事实文案 +「重试」按钮；空（无目标）→ 引导句 + 入口；成功 → 目标内容。

#### Scenario: 首屏加载

- **WHEN** 请求已发出且首次尚未返回
- **THEN** 展示 `variant="hero"` 骨架块
- **AND** 不展示问句与目标名

#### Scenario: 取数失败

- **WHEN** `/api/home/today` 请求失败（网络错误或非 2xx）
- **THEN** 展示「加载失败，请稍后重试」与「重试」按钮
- **AND** 点「重试」只重取该块，请求中按钮变「重试中…」并禁用

#### Scenario: 重试成功

- **WHEN** 用户点「重试」且本次请求成功
- **THEN** 失败块消失，正常内容出现

### Requirement: 焦点区视觉层次

今日焦点区 SHALL 以卡片呈现，内部按 visual-theme v2 字阶形成单向动线：小标签「今天完成了吗？」`text-label-sm`（仅未完成态出现）→ 目标名 `text-hero`（`font-headline`）→ 锚点胶囊（`rounded-pill` + `bg-pill` + `text-label-sm`，前置 target 图标，文案保持「锚点：…」）→ 1px 分隔线 → 打卡动作区（主按钮 + 降级入口两个通栏胶囊，见 `homepage-checkin-action`）；无并列信息干扰，同一事实不在一处以上重复表述。

#### Scenario: 查看未完成态焦点区

- **WHEN** 用户查看有目标且未打卡的今日焦点区
- **THEN** 目标名为 `text-hero`（28/34 700）主标题、小标签为 `text-label-sm` 副级
- **AND** 锚点以胶囊样式弱化展示
- **AND** 整体位于 `rounded-card` 卡片容器内

#### Scenario: 完成态焦点区

- **WHEN** 用户查看有目标且已打卡的今日焦点区
- **THEN** 分隔线以下为对勾图形 + 一句结论（`text-card-title`）
- **AND** 卡片内不出现问句、徽章、打卡入口

#### Scenario: 锚点文案契约不变

- **WHEN** 目标锚点非空
- **THEN** chip 内文案为「锚点：{anchor}」规格原文
- **AND** 锚点为空时不渲染 chip
