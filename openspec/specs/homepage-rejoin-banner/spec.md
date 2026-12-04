# homepage-rejoin-banner Specification

## Purpose

断签归队横幅：连续漏 2 天时在今日面板顶部出现无羞辱的归队入口，一键归队滚动到打卡引导；goal 与数据全程无损，打卡即归队。

## Requirements

### Requirement: 断签判定口径与归队端点

系统 SHALL 提供 `GET /api/home/rejoin`，返回 `{ broken, missedDays, lastCheckInDate }`。主目标选取沿用 homepage-today-focus 口径；连续漏天数 = 从最近一次 done 记录次日数到今天（含两端；从未打卡则从目标创建日数起；今天未打卡计入漏），broken = 连续漏 ≥2 天；lastCheckInDate 为最近一次 done 记录的 ISO 日期或 null。无目标返回 `{broken:false, missedDays:0, lastCheckInDate:null}`。不新增表，查询层计算，goal.status 全程保持 active 不变。

#### Scenario: 连续漏 2 天判定为断签

- **WHEN** 主目标最近一次 done 为前天，今天与昨天均无 done 记录
- **THEN** 返回 broken=true、missedDays=2、lastCheckInDate=前天日期

#### Scenario: 仅漏 1 天不断签

- **WHEN** 主目标最近一次 done 为昨天，今天无 done 记录
- **THEN** 返回 broken=false、missedDays=1

#### Scenario: 今天打过卡不断签

- **WHEN** 主目标今天存在 done 记录
- **THEN** 返回 broken=false、missedDays=0、lastCheckInDate=今天日期

#### Scenario: 从未打卡

- **WHEN** 主目标创建于 4 天前且无任何 done 记录
- **THEN** 返回 broken=true、missedDays=5（创建日至今天含两端）、lastCheckInDate=null

#### Scenario: 无进行中目标

- **WHEN** dev-user 无 active 目标
- **THEN** 返回 200，`{broken:false, missedDays:0, lastCheckInDate:null}`

### Requirement: 断签横幅展示

今日面板 SHALL 在今日焦点区上方渲染断签横幅：主文案「断签不清零，进度都还在」、副文案「已断签 {missedDays} 天 · 随时归队」、按钮「一键归队」。文案为事实陈述，不出现红色警示、"连续/streak/失败"等羞辱或 glorify 字样；broken=false 时不渲染横幅。

#### Scenario: 断签中查看今日面板

- **WHEN** rejoin 返回 broken=true 且 missedDays=3
- **THEN** 焦点区上方展示横幅，副文案为「已断签 3 天 · 随时归队」
- **AND** 不出现红色/叉号/连续天数 glorify 文案

#### Scenario: 未断签

- **WHEN** rejoin 返回 broken=false
- **THEN** 今日面板不渲染横幅

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口滚动浏览今日面板
- **THEN** 横幅、焦点区与进度卡片完整可见，不被固定底部导航遮挡

### Requirement: 一键归队行为

点击「一键归队」SHALL 平滑滚动到今日焦点区引导打卡；不修改目标参数、不删除任何打卡记录、不发起打卡请求。

#### Scenario: 点击归队按钮

- **WHEN** 用户点击「一键归队」
- **THEN** 页面平滑滚动至今日焦点区
- **AND** goal 参数与全部打卡记录保持不变，无 POST 请求发出

### Requirement: 打卡后横幅自动消失

打卡成功后系统 SHALL 重新拉取归队状态，broken 自动变为 false，横幅消失，无需手动刷新页面。

#### Scenario: 归队打卡解除断签

- **WHEN** 断签中用户在今日焦点区打卡成功
- **THEN** 横幅消失，进度卡片当日格点亮（联动 homepage-progress-summary 刷新）

### Requirement: 首屏加载与失败均静默

横幅是**可选的辅助块**（低干预原则）：首屏取数未返回时 SHALL 不渲染骨架、不占位；取数失败时 SHALL 不渲染失败块与重试按钮；两者均不出现任何加载或错误文案。

#### Scenario: 首屏加载

- **WHEN** 进入今日 tab 且 `/api/home/rejoin` 首次请求尚未返回
- **THEN** 焦点区上方无横幅、无骨架、无占位留白
- **AND** 页面其余块正常渲染

#### Scenario: 取数失败

- **WHEN** `/api/home/rejoin` 请求失败
- **THEN** 今日面板不渲染横幅，也不出现错误提示

> 静默是设计意图，不是缺口：横幅只在「确实断签」时才有意义，为一条大多数日子都不出现的提示做骨架与重试，代价大于收益。今日页其它单数据源块（焦点区、进度摘要卡）仍必须给骨架与失败块，见 `visual-theme` 的「块级状态三件套」。

### Requirement: 视觉约束

横幅 SHALL 遵循 visual-theme v2 与壳基座：卡片（`rounded-card` + `bg-card` + `border-hairline` + `shadow-card`）、仅 v2 色板 token、字号仅七级字阶（主文案 `text-card-title`，副文案 `text-label-sm`）；归队按钮用 `pill-outline` 次按钮。

#### Scenario: 视觉审计

- **WHEN** 检查 RejoinBanner 的样式类
- **THEN** 无新色相、无第 6 种字号，卡片基座与焦点区一致