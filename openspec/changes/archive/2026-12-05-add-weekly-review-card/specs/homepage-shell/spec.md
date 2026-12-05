# homepage-shell Specification（变更增量）

> 本增量直接以**已归档的主规格** `openspec/specs/homepage-shell/spec.md` 为基线（`rework-homepage-first-screen` 于 2026-12-04 归档：底栏收缩为 3 入口，「复盘与同伴为弱化占位入口」整条已删除）。
> 合入时以本文件对应 Requirement 全文替换同名 Requirement。
> 本变更把「复盘」以**真实内容面板**身份加回导航；`rework` 删除的占位 Requirement **不恢复**，「同伴」维持删除态。
> 改动两条 Requirement：「底部导航切换面板」「图标底部导航」。其余（默认展示今日面板、移动端优先布局、品牌栏、内容卡片基座）不动。

## Requirements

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
