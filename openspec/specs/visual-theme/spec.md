# visual-theme Specification

## Purpose

全站视觉语言（v2，2026-12-04 起）：中性冷灰底 + 纯白卡 + 近黑文字的编辑感体系，7 级字阶与胶囊组件语言。约束所有页面的用色、字形、圆角与阴影，保证"克制、清晰、不刺眼"的产品调性。

## Requirements

### Requirement: 色板约束

全站 SHALL 只使用 v2 色板中的颜色，不得引入色板外的色值：

| 语义 | 值 | 允许用途 |
| --- | --- | --- |
| canvas | `#F6F6F8` | 页面底色 |
| card | `#FFFFFF` | 卡片、输入框底 |
| ink | `#141416` | 主文字、主按钮底、图标 |
| on-ink | `#FFFFFF` | 主按钮文字 |
| muted | `#52525B` | 次要文字 |
| pill | `#F1F1F4` | 胶囊底、次级底色 |
| hairline | `#E6E6EB` | 1px 描边、分隔线 |
| success-tint / success-ink | `#ECFDF5` / `#15803D` | 仅状态徽章 |
| error-tint / error-ink | `#FEF2F2` / `#B91C1C` | 仅表单与动作错误 |
| warn-tint / warn-ink | `#FFFBEB` / `#92400E` | 仅体检预警 |
| today-ring | `#2563EB` | 仅今日格描边 |
| dot-accent | `#EF4444` | 仅品牌字旁的小圆点 |

#### Scenario: 主题 token 审计

- **WHEN** 检查 `index.css` 全部颜色 token
- **THEN** 每个 token 取值属于上表，或为上表颜色的透明度派生
- **AND** 不存在 v1 的奶油底 `#F7F1E8`、暖橙 `#E8703A`、暖棕 `#3A2E26`

#### Scenario: 语义色的用途边界

- **WHEN** 某处需要表达成功、失败或警告
- **THEN** 成功仅用于"进行中 / 已完成"徽章，失败仅用于表单错误与动作失败提示，警告仅用于体检预警
- **AND** 历史打卡格不使用红、绿语义色，漏打仍为浅灰胶囊

### Requirement: 七级字阶

全站字号 SHALL 封死为 7 级：hero 28px/700、metric 26px/700、card-title 16px/600、body-md 14px/400、label-lg 14px/600、label-sm 12px/500、mono-sm 12px/500，不允许第 8 种字号。

#### Scenario: 字号审计

- **WHEN** grep 前端源码全部字号类
- **THEN** 仅出现 `text-hero`、`text-metric`、`text-card-title`、`text-body-md`、`text-label-lg`、`text-label-sm`、`text-mono-sm` 七种语义字号，或 SVG 内部字号
- **AND** 不存在 `text-xl`、`text-2xl`、`text-lg` 等越级类与任意值字号

### Requirement: 字体族

正文 SHALL 使用 Inter，标题与品牌字使用 Plus Jakarta Sans，日期与数字使用 JetBrains Mono 并开启 `tabular-nums`；三款字体以本地依赖提供，不依赖外部 CDN。

#### Scenario: 字体加载

- **WHEN** 构建产物在离线环境打开
- **THEN** 英文与数字仍呈现设计稿字体
- **AND** 中文回落系统无衬线字体，不出现方框或空白

### Requirement: 形状与阴影

卡片 SHALL 使用 24px 圆角、1px hairline 描边、纯白卡底与 `0 2px 12px rgb(20 20 22 / 0.04)` 阴影；胶囊使用全圆角；输入框 14px 圆角；日历格 8px 圆角。底部 dock 使用 `0 8px 28px rgb(20 20 22 / 0.10)`。

#### Scenario: 查看任一内容面板

- **WHEN** 用户查看今日焦点、进度、目标、复盘或助手面板
- **THEN** 面板为 `rounded-card border border-hairline bg-card shadow-card` 白卡
- **AND** 阴影为中性色低透明度投影，不使用暖色或纯黑重投影

### Requirement: 组件语言

主按钮 SHALL 为近黑实心胶囊（`bg-ink text-on-ink`，高度 56px），次按钮为白底 hairline 描边胶囊；底部导航 SHALL 为浮动胶囊 dock（底部 16px 悬浮、全圆角、选中项为 ink 实心胶囊）。dock 的入口数量与清单 SHALL 以 `homepage-shell` 的「图标底部导航」Requirement 为唯一来源，本条不重复规定数字。

#### Scenario: 查看今日页主操作

- **WHEN** 用户尚未打卡
- **THEN** 主操作为近黑实心胶囊按钮，次要动作为文字按钮
- **AND** 不存在橙色实心主按钮

#### Scenario: 查看底部导航

- **WHEN** 用户切换到任意 tab
- **THEN** dock 悬浮于内容之上且左右留白，选中入口为 ink 实心胶囊
- **AND** dock 不遮挡最后一张卡片

#### Scenario: 计划确认卡片

- **WHEN** 查看助手面板的计划草案确认卡片与提案卡片（add-case-grounded-plan-flow）
- **THEN** 卡片复用白卡基座（`rounded-card border border-hairline bg-card shadow-card`），按钮为既有胶囊（`pill` / `pill-outline`）
- **AND** 只用 v2 色板 token 与七级字阶，不引入新色相、不新增循环动效

### Requirement: 块级状态三件套

每个独立取数的卡片块 SHALL 只用三种共享外观表达非成功态，不得各自发明第四种；三者形状与文案口径写死如下：

| 状态 | 外观 | 约束 |
| --- | --- | --- |
| 首屏加载 | 骨架块 | 仅 `animate-pulse` + `bg-pill` + `rounded-cell` 灰条；外层 `aria-busy="true"`、骨架本体 `aria-hidden="true"`；不出现真实文案或数字 |
| 失败 | 失败块 | 一句事实文案「加载失败，请稍后重试」+ 「重试」按钮；按钮用 `pill-outline` + `pill-sm`；重试中文案「重试中…」且禁用 |
| 空 | 空态 | 一句话说明现状（如「还没有进行中的目标」）+ 可选一个出口按钮（`pill` 主按钮）；不得只留空白 |

#### Scenario: 骨架视觉审计

- **WHEN** 检查任一骨架块
- **THEN** 灰条仅用 `bg-pill`，带 `animate-pulse` 与 `rounded-cell`，无边框、无阴影、无文字
- **AND** 出现 `aria-busy="true"` 与 `aria-hidden="true"`，不引入 `aria-live`

#### Scenario: 失败块文案口径

- **WHEN** 任一取数块请求失败
- **THEN** 文案固定为「加载失败，请稍后重试」，不出现「出错了」「哎呀」「网络异常了」等口吻
- **AND** 按钮文案为「重试」，请求中变「重试中…」并禁用

#### Scenario: 空态不留白

- **WHEN** 请求成功但业务上无内容
- **THEN** 该块给出至少一句话说明现状
- **AND** 若存在明确的下一步（如去创建目标），附带一个出口按钮

### Requirement: 热力图三态视觉

热力图（首页本月天数格与进度页月历）SHALL 只表达三种已发生状态，且互不混淆：已打卡 `bg-ink text-on-ink`、补签 `bg-ink text-on-ink` + 右上角 `bg-on-ink` 圆点、未打卡 `bg-pill text-muted`；非应打卡日为透明格，未来日为透明格（可加虚线描边，仅进度页月历会渲染到未来日，首页热力图不含未来日）。三者 SHALL 只用 v2 色板，不引入新色相，不得用红色或叉号表达任何一态。

#### Scenario: 三态可区分

- **WHEN** 同一月历里同时存在三种状态
- **THEN** 无点实心 / 带角点实心 / 浅灰三者在灰度下仍可区分

#### Scenario: 补签不引新色

- **WHEN** 检查补签格样式
- **THEN** 仅用 `ink` / `on-ink` / `card` / `pill`，无新色值

#### Scenario: 首页格子只到今天

- **WHEN** 查看首页今日 tab 的本月天数格
- **THEN** 格数等于本月已过天数，不出现代表未来的虚线格

### Requirement: 展示禁令

全站 SHALL 继续遵守展示禁令：不展示连续打卡天数或 streak；漏打卡显示为浅灰格，不标红、不打叉；断签不清零；文案只陈述事实，不催促、不羞辱；趋势图纵轴只有完成率。唯一例外为断签横幅副文案「已断签 {N} 天 · 随时归队」（须 12px 弱化、不用语义色，条件见 `openspec/shared-contract-baseline.md` 第 1.10 节）。

#### Scenario: 打卡历史格

- **WHEN** 查看首页本月天数格或进度页月历热力图
- **THEN** 已打卡为 ink 实心格、补签为 ink 实心格带右上角 `on-ink` 小圆点、漏打为 pill 浅灰格；进度页月历里的未来日为虚线空格外框
- **AND** 不出现红叉、红色边框或"失败"字样
