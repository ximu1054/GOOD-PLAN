# homepage-shell Specification

## Purpose

首页应用壳：移动端优先的页面骨架与底部导航，为首页各功能单元提供挂载基座。壳自身（导航与布局）不取数，挂载的功能单元自行调用 API。

## Requirements

### Requirement: 默认展示今日面板

应用 SHALL 在打开时默认选中"今日"tab 并展示今日内容区。

#### Scenario: 首次打开

- **WHEN** 用户打开应用首页
- **THEN** 底部导航中"今日"处于选中态
- **AND** 内容区展示今日面板

### Requirement: 底部导航切换面板

应用 SHALL 提供"今日 / 进度 / 目标 / 复盘"四个可用 tab，点击后切换对应内容面板并更新导航选中态。

#### Scenario: 切换到进度

- **WHEN** 用户点击底部导航"进度"
- **THEN** 内容区展示进度面板
- **AND** "进度"变为选中态，"今日"取消选中态

#### Scenario: 切换到目标

- **WHEN** 用户点击底部导航"目标"
- **THEN** 内容区展示目标面板
- **AND** "目标"变为选中态

#### Scenario: 切换到复盘

- **WHEN** 用户点击底部导航"复盘"
- **THEN** 内容区展示复盘面板（周报卡）
- **AND** "复盘"变为选中态，其余入口取消选中态
- **AND** 取数由复盘面板自身发起，壳不取数

### Requirement: 移动端优先布局

应用 SHALL 采用移动端优先布局：底部导航固定于视口底部，内容区独立滚动。

#### Scenario: 移动视口浏览

- **WHEN** 用户在移动视口（宽度 ≤ 480px）打开应用并滚动内容区
- **THEN** 底部导航保持固定可见
- **AND** 内容区滚动不影响导航位置

### Requirement: 品牌栏

壳 SHALL 在内容区上方展示品牌栏：左侧品牌名「归队」（`text-card-title`，16px/600），右侧客户端本地日期（12px 弱化纯文字，格式 `M月D日 · 周X`）；日期不依赖任何 API。品牌栏整体弱化为页面次要信息，SHALL 不与今日内容争夺视觉焦点：品牌名不得用 `text-hero`，日期不得加卡片式描边（`border-*`）、底色（`bg-*`）或阴影（`shadow-*`）。

#### Scenario: 打开应用查看品牌栏

- **WHEN** 用户打开首页任意 tab
- **THEN** 顶部展示「归队」与当前本地日期（如「12月3日 · 周四」）
- **AND** 日期为弱化小字，不抢内容焦点

#### Scenario: 品牌栏不与主标题争焦点

- **WHEN** 用户查看有进行中目标的今日面板
- **THEN** 页面最大字号节点是目标名（`text-hero`），品牌名为 `text-card-title`
- **AND** 日期节点 className 不含 `bg-card`、不含 `shadow-card`

### Requirement: 图标底部导航

底部导航 SHALL 为浮动胶囊 dock：距底 16px 悬浮、`rounded-pill` + `border-hairline` + `bg-card` + `shadow-dock`、4 个入口等分、内容宽上限 480px 居中；每个入口为「图标 20px + `text-label-sm`」双层结构并配线稿图标（今日/进度/目标/复盘）；选中态为 `bg-ink` 实心胶囊 + `text-on-ink` 加粗并保留 aria-current；导航不遮挡内容区。导航 SHALL 只包含能进入真实内容面板的入口，不提供指向占位内容的入口。

#### Scenario: 查看底部导航

- **WHEN** 用户查看底部导航
- **THEN** 4 个入口均含 1 个装饰性 svg 图标（aria-hidden）与文字标签
- **AND** 选中入口为 ink 实心胶囊加粗，未选中入口为 muted 色，无 55% 透明度弱化入口

#### Scenario: 切换 tab 选中态跟随

- **WHEN** 用户点击任一导航入口
- **THEN** 该入口图标与文字变为 ink 实心胶囊加粗且 aria-current=page
- **AND** 其余入口恢复弱化色

#### Scenario: 不出现占位入口

- **WHEN** 用户查看底部导航
- **THEN** 不存在「同伴」入口
- **AND** 页面上不出现任何「××功能即将上线」文案

### Requirement: 内容卡片基座

壳的内容区 SHALL 以卡片承载各面板：各 tab 面板均为 `rounded-card` + `bg-card` + `border-hairline` + `shadow-card`；内容区底部留白（`pb-28`）SHALL 保证最后一张卡不被浮动 dock 遮挡。

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口查看今日面板
- **THEN** 焦点区卡片与主按钮完整可见，不与固定底部导航重叠
