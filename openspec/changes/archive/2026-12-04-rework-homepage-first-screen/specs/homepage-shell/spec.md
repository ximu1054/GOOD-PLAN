# homepage-shell Specification（变更增量）

> 本增量修改三条 Requirement（品牌栏、图标底部导航、内容卡片基座），并删除「复盘与同伴为弱化占位入口」整条。
> 合入时以本文件对应 Requirement 全文替换 `openspec/specs/homepage-shell/spec.md` 中的同名 Requirement；被删除的 Requirement 从该文件整条移除。
> 其余 Requirement（默认展示今日面板、底部导航切换面板、移动端优先布局）不改动。

## Requirements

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

底部导航 SHALL 为浮动胶囊 dock：距底 16px 悬浮、`rounded-pill` + `border-hairline` + `bg-card` + `shadow-dock`、3 个入口等分、内容宽上限 480px 居中；每个入口为「图标 20px + `text-label-sm`」双层结构并配线稿图标（今日/进度/目标）；选中态为 `bg-ink` 实心胶囊 + `text-on-ink` 加粗并保留 aria-current；导航不遮挡内容区。导航 SHALL 只包含能进入真实内容面板的入口，不提供指向占位内容的入口。

#### Scenario: 查看底部导航

- **WHEN** 用户查看底部导航
- **THEN** 3 个入口均含 1 个装饰性 svg 图标（aria-hidden）与文字标签
- **AND** 选中入口为 ink 实心胶囊加粗，未选中入口为 muted 色

#### Scenario: 切换 tab 选中态跟随

- **WHEN** 用户点击任一导航入口
- **THEN** 该入口图标与文字变为 ink 实心胶囊加粗且 aria-current=page
- **AND** 其余入口恢复弱化色

#### Scenario: 不出现占位入口

- **WHEN** 用户查看底部导航
- **THEN** 不存在「复盘」「同伴」入口
- **AND** 页面上不出现任何「××功能即将上线」文案

### Requirement: 内容卡片基座

壳的内容区 SHALL 以卡片承载各面板：各 tab 面板均为 `rounded-card` + `bg-card` + `border-hairline` + `shadow-card`；内容区底部留白（`pb-28`）SHALL 保证最后一张卡不被浮动 dock 遮挡。

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口查看今日面板
- **THEN** 焦点区卡片与主按钮完整可见，不与固定底部导航重叠

## Removed Requirements

### Requirement: 复盘与同伴为弱化占位入口

**Reason**：两个入口点击进入后只有一句「功能即将上线」，不提供任何价值，却占掉 dock 40% 宽度，把真正可用的三个入口挤小；MVP 未排期复盘与同伴（YAGNI）。

**Migration**：无需迁移。三个真实入口（今日/进度/目标）保留原位置与选中态规则；将来做复盘或同伴时，随该能力的变更提案一并把入口加回 `图标底部导航` Requirement 并补 Scenario。
