# homepage-goals-tab Specification

> 数据源：真实 API `GET /api/home/goals`、`POST /api/home/goals`、`PUT /api/home/goals/{id}/archive`、`POST /api/home/goals/checkup`（本地 MySQL 8，`goal` 表）。
> 前置决策：**D1** 只允许 1 个 active 目标（偏离产品方案「同时在追 ≤3 个」，用户明确决策）；**D3** 目标体检走内置规则，不引入 Spring AI。

## Purpose

目标 tab：查看当前进行中目标、创建目标（含内置规则体检）、归档目标并回看已归档列表。治「目标一开始就被设错」：在创建前给出可忽略的过量预警；归档只改目标状态，**不删除任何历史打卡**（断签无损原则的延伸）。

> 术语：建立目标的唯一用词为「创建」；用户可见文案不出现「定」「新建」。

## Requirements

### Requirement: 目标数据契约

系统 SHALL 以 `GoalResponse` 表达目标，字段全集为 `{ id, title, description, miniAction, anchor, status, createdAt, archivedAt }`；`status` 取值仅 `active` / `archived`；`description` / `miniAction` / `anchor` / `archivedAt` 可空。

#### Scenario: 进行中目标

- **WHEN** 返回 `status=active` 的目标
- **THEN** `archivedAt` 为 null

#### Scenario: 已归档目标

- **WHEN** 返回 `status=archived` 的目标
- **THEN** `archivedAt` 非空

### Requirement: 目标清单查询端点

系统 SHALL 提供 `GET /api/home/goals`，返回 `{ activeGoal: GoalResponse | null, archivedGoals: GoalResponse[] }`。`activeGoal` 沿用 `homepage-today-focus` 的主目标口径（C2：dev-user 的 active 目标中创建最早者；因 D1 至多一个）；`archivedGoals` 按 `archivedAt` 倒序。

#### Scenario: 存在进行中目标

- **WHEN** 请求端点且 dev-user 存在 active 目标
- **THEN** 返回 200，`activeGoal` 为该目标的完整字段

#### Scenario: 无进行中目标

- **WHEN** 请求端点且 dev-user 无 active 目标
- **THEN** 返回 200，`activeGoal` 为 null

#### Scenario: 多个已归档目标

- **WHEN** 存在多个 `status=archived` 目标
- **THEN** `archivedGoals` 按 `archivedAt` 从新到旧排列

### Requirement: 创建目标端点

系统 SHALL 提供 `POST /api/home/goals`（请求体 `{ title, description, miniAction, anchor }`，四个字段必 present），创建 `status=active`、`createdAt=当前时间`、`archivedAt=null` 的目标（title / description / miniAction / anchor 去除首尾空白）并返回 201 `GoalResponse`。`title` 必填；`description` 无长度限制；`title` / `miniAction` / `anchor` 超过 255 字符返回 400。

#### Scenario: 创建成功

- **WHEN** 请求体 title 非空、无进行中目标
- **THEN** 返回 201，目标 `status=active`、`archivedAt=null`
- **AND** 清单查询的 `activeGoal` 变为该目标

#### Scenario: 目标名为空白

- **WHEN** title 为 null、空串或仅空白
- **THEN** 返回 400，不写入任何目标

#### Scenario: 字段超长

- **WHEN** title / miniAction / anchor 任一超过 255 字符
- **THEN** 返回 400，不写入任何目标

#### Scenario: 可选字段为空白

- **WHEN** description / miniAction / anchor 为 null 或仅空白
- **THEN** 创建成功且对应字段存为 null（不存空串）

### Requirement: 单进行中目标约束

系统 SHALL 只允许 dev-user 同时存在 1 个 `active` 目标；已有 active 时创建返回 409；目标 tab 在已有 active 时 SHALL 不渲染创建表单，并展示「同时只追 1 个目标，归档后可创建」提示。

#### Scenario: 后端拒绝重复创建

- **WHEN** 已存在 active 目标时请求创建
- **THEN** 返回 409，不写入任何目标

#### Scenario: 前端隐藏创建入口

- **WHEN** 目标 tab 的 `activeGoal` 非 null
- **THEN** 不展示创建表单与「创建目标」按钮
- **AND** 展示「同时只追 1 个目标，归档后可创建」提示

### Requirement: 归档目标端点

系统 SHALL 提供 `PUT /api/home/goals/{id}/archive`：把 `status=active` 的目标置为 `status=archived`、`archivedAt=当前时间`，返回 200 `GoalResponse`；目标不存在或非 active 时返回 409（沿用既有状态冲突语义）。归档 SHALL 不删除、不清空、不改写任何 `check_in` 记录。

#### Scenario: 归档成功

- **WHEN** 对 active 目标请求归档
- **THEN** 返回 200，`status=archived`、`archivedAt` 非空
- **AND** 该目标从 `activeGoal` 消失并出现在 `archivedGoals`

#### Scenario: 历史打卡保留

- **WHEN** 目标存在历史 `check_in` 记录并被归档
- **THEN** 所有 `check_in` 记录保持原样
- **AND** 首页今日 / 统计按「无进行中目标」展示空态（本变更不新增按归档目标统计）

#### Scenario: 归档非进行中目标

- **WHEN** 目标不存在，或目标已是 `archived`
- **THEN** 返回 409，不修改任何数据

### Requirement: 目标体检端点

系统 SHALL 提供 `POST /api/home/goals/checkup`（请求体同新建），返回 `{ warnings: [{ code, message, suggestion }] }`。体检为干跑：不读取、不写入目标，不校验 title；无命中时 `warnings` 为空数组。

#### Scenario: 干跑不写入

- **WHEN** 请求体检
- **THEN** 返回 200 且不产生任何 `goal` 记录

#### Scenario: 无预警

- **WHEN** 目标量与最小动作均不命中规则
- **THEN** 返回 200，`warnings` 为空数组

### Requirement: 目标量过大预警

体检 SHALL 在去除首尾空白后的 `title` 或 `description` 中匹配「数字 + 计数类量词」（`个/遍/页/次/组/道/条/杯/公里/kg/斤`），取最大数字 `n` 及其所在匹配的单位 `unit`；`n >= 30` 时返回 `code=volume_too_large` 的预警，message 为「目标量偏大（{n}{unit}），更难持续」，suggestion 为「建议先降到约 {ceil(n/5)}{unit}（原目标的 1/5），或只保留 15 秒能干完的版本」。

#### Scenario: 达到阈值

- **WHEN** title 为「每天背 100 个单词」
- **THEN** 返回一条 `volume_too_large` 预警，`n=100`
- **AND** suggestion 给出约 20 个（100 的 1/5 向上取整）

#### Scenario: 阈值边界

- **WHEN** 目标量为「30 个」或「29 个」
- **THEN** 「30 个」命中，「29 个」不命中

#### Scenario: 非计数单位不命中

- **WHEN** title 为「每天运动 30 分钟」
- **THEN** 不返回 `volume_too_large` 预警

#### Scenario: 描述同样参与

- **WHEN** title 不含数字，description 含「每天 50 个」
- **THEN** 返回 `volume_too_large` 预警

### Requirement: 缺少最小动作预警

当 `miniAction` 为 null 或仅空白时，体检 SHALL 返回 `code=missing_mini_action` 的预警，message 为「还没设置最小动作，状态不好时只能硬撑或放弃」，suggestion 为「填一个 15 秒内能完成的动作，状态不好时用它降级」。

#### Scenario: 未填最小动作

- **WHEN** 请求体检时 `miniAction` 为空白
- **THEN** 返回一条 `missing_mini_action` 预警

#### Scenario: 规则顺序

- **WHEN** 同时命中「量过大」与「缺少最小动作」
- **THEN** `warnings` 中 `volume_too_large` 在前、`missing_mini_action` 在后

### Requirement: 进行中目标展示

目标 tab SHALL 以圆角卡片展示当前进行中目标：标签「当前目标」→ 目标名 → 描述（非空时展示，最多两行）→「最小动作：{miniAction}」（非空时展示）→ 锚点 chip（非空时展示，样式与今日焦点一致）→「自 {M月D日} 起」。

#### Scenario: 查看进行中目标

- **WHEN** `activeGoal` 非 null
- **THEN** 卡片展示目标名、起始日期，并按有无展示描述 / 最小动作 / 锚点
- **AND** 卡片内不出现任何连续天数（streak）数字

#### Scenario: 目标无描述与锚点

- **WHEN** 目标的 description 与 anchor 均为 null
- **THEN** 不渲染描述行与锚点 chip，卡片其余内容正常展示

### Requirement: 归档交互两步确认

进行中目标卡片 SHALL 提供归档入口；点击后先展示确认文案「归档后历史打卡保留。确认归档？」与「确认归档」「取消」两个动作，确认后才调用归档端点。

#### Scenario: 首次点击不归档

- **WHEN** 用户点击「归档目标」
- **THEN** 展示确认文案与两个动作
- **AND** 不发起归档请求

#### Scenario: 取消归档

- **WHEN** 用户点击「取消」
- **THEN** 确认文案消失，目标卡片保持原样

#### Scenario: 确认归档

- **WHEN** 用户点击「确认归档」且请求成功
- **THEN** 重新拉取清单：当前目标卡片消失、新建表单出现、该目标进入已归档列表

### Requirement: 已归档目标列表

目标 tab SHALL 在 `archivedGoals` 非空时展示「已归档」区块，按接口返回顺序列出目标名与「已归档 · {M月D日}」；`archivedGoals` 为空时不渲染该区块。

#### Scenario: 查看已归档列表

- **WHEN** `archivedGoals` 非空
- **THEN** 每个目标项展示目标名与归档日期
- **AND** 顺序与接口返回一致

#### Scenario: 无已归档目标

- **WHEN** `archivedGoals` 为空数组
- **THEN** 不渲染「已归档」区块

### Requirement: 创建目标表单

当 `activeGoal` 为 null 时，目标 tab SHALL 展示创建表单（标题「创建一个目标」）：目标名（必填）、描述（选填）、最小动作（选填）、锚点（选填）与「创建目标」按钮；目标名为空白时 SHALL 不发起请求并提示「请填写目标名」。目标名 / 最小动作 / 锚点三字段 SHALL 带 `maxLength=255`（与后端上限一致），描述不限长。表单 SHALL 提供「取消」：点击后收起表单、清空输入，并在原位给出「创建目标」入口以便重新打开。

#### Scenario: 无进行中目标

- **WHEN** `activeGoal` 为 null
- **THEN** 展示创建表单与四个字段

#### Scenario: 取消创建

- **WHEN** 用户在表单内点击「取消」
- **THEN** 表单收起、输入清空，同一位置给出「创建目标」入口
- **AND** 再次打开时字段为空

#### Scenario: 字段长度上限

- **WHEN** 用户在目标名 / 最小动作 / 锚点输入超过 255 字
- **THEN** 输入框在 255 字处停止接收，不出现「提交后才知道超长」的情况

#### Scenario: 目标名为空白

- **WHEN** 用户未填写目标名即提交
- **THEN** 展示「请填写目标名」，不发起体检或创建请求

#### Scenario: 创建成功

- **WHEN** 体检通过或用户选择「仍然创建」且创建成功
- **THEN** 重新拉取清单：表单收起、展示新的当前目标卡片、该目标出现在清单

### Requirement: 体检预警交互

表单提交 SHALL 先调用体检端点；有预警时 SHALL 不创建，展示每条预警的 message 与 suggestion，并提供「按建议调整」与「仍然创建」两个动作；用户修改任一字段后 SHALL 清空预警并恢复为「创建目标」。

#### Scenario: 有预警不创建

- **WHEN** 体检返回非空 warnings
- **THEN** 不调用创建端点
- **AND** 展示预警文案与两个动作

#### Scenario: 仍然创建

- **WHEN** 用户在预警状态下点击「仍然创建」
- **THEN** 调用创建端点，成功后按创建成功流程刷新

#### Scenario: 按建议调整

- **WHEN** 用户点击「按建议调整」
- **THEN** 预警清空，回到可编辑表单，不创建目标

#### Scenario: 编辑清空预警

- **WHEN** 用户在预警状态下修改任一表单字段
- **THEN** 预警清空，「仍然创建」恢复为「创建目标」

### Requirement: 加载与失败反馈

目标 tab SHALL 在取数中展示「加载中…」；清单请求失败展示「加载失败，请稍后重试」；提交中禁用按钮并展示「提交中…」；创建失败（非 409）展示「提交失败，请重试」，409 展示「已有进行中目标，请先归档」，且保留表单内容；归档失败展示「归档失败，请重试」，且失败后不展示过期数据或伪装成功。

#### Scenario: 清单加载失败

- **WHEN** `GET /api/home/goals` 失败（网络错误或非 2xx）
- **THEN** 展示「加载失败，请稍后重试」

#### Scenario: 创建失败

- **WHEN** 体检或创建请求失败（非 409）
- **THEN** 展示「提交失败，请重试」，表单内容保留

#### Scenario: 创建冲突（409）

- **WHEN** 创建请求返回 409
- **THEN** 展示「已有进行中目标，请先归档」，表单内容保留

#### Scenario: 归档失败

- **WHEN** 归档请求失败
- **THEN** 展示「归档失败，请重试」，当前目标卡片保持展示

### Requirement: 目标面板替换占位

应用 SHALL 在用户切换到「目标」tab 时展示目标面板（进行中目标卡片或新建表单），不再展示「目标功能即将上线」占位文案；品牌栏与底部导航 SHALL 保持可见，「目标」为选中态。

#### Scenario: 切换到目标

- **WHEN** 用户点击底部导航「目标」
- **THEN** 内容区展示目标面板，不出现占位文案
- **AND** 品牌栏与底部导航保持可见，「目标」为选中态、「今日」取消选中态

### Requirement: 视觉层次与展示禁令

目标 tab 的面板 SHALL 使用 `rounded-card` + `bg-card` + `border-hairline` + `shadow-card` 的卡片基座（与壳/今日面板一致）；进行中目标带 `bg-success-tint` / `text-success-ink` 徽章，体检预警用 `bg-warn-tint` / `text-warn-ink`，表单输入用 `rounded-input`；字号只取 visual-theme v2 的七级字阶；颜色只用 v2 色板 token；不展示任何连续天数 / streak，不使用鸡汤、催促或羞辱文案；移动视口（宽度 ≤ 480px）下归档确认按钮与新建表单不被浮动 dock 遮挡。

#### Scenario: 视觉与文案约束

- **WHEN** 用户查看目标 tab 的任意状态
- **THEN** 面板位于圆角卡片内，字号、颜色与柔和暖色阴影均取自既有规范
- **AND** 页面不出现 streak / 连续天数、催促或羞辱字样

#### Scenario: 移动视口操作

- **WHEN** 用户在宽度 ≤ 480px 视口滚动目标 tab
- **THEN** 归档确认按钮与「创建目标」按钮完整可见且可点击，不与底部导航重叠
- **AND** 长目标名 / 锚点 / 归档目标名换行或截断，不产生横向滚动

#### Scenario: 已归档列表较长

- **WHEN** 已归档目标多到内容区超出一屏
- **THEN** 内容区可独立滚动，最后一项可滚动到固定底部导航上方完整可见
