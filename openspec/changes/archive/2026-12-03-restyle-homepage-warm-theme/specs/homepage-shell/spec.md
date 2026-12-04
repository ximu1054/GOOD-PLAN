# homepage-shell Specification（变更增量）

> 本增量全部为新增 Requirement，合入时追加到既有 specs/homepage-shell/spec.md。

## Requirements

### Requirement: 品牌栏

壳 SHALL 在内容区上方展示品牌栏：左侧品牌名「归队」（16px/600），右侧客户端本地日期（12px 弱化，格式 `M月D日 · 周X`）；日期不依赖任何 API。

#### Scenario: 打开应用查看品牌栏

- **WHEN** 用户打开首页任意 tab
- **THEN** 顶部展示「归队」与当前本地日期（如「12月3日 · 周四」）
- **AND** 日期为弱化小字，不抢内容焦点

### Requirement: 图标底部导航

底部导航 SHALL 为「图标 22px + 文字 12px」双层结构，5 个入口各配线稿图标（今日/进度/目标/复盘/同伴）；选中态暖橙加粗并保留 aria-current；占位入口 55% 透明度弱化；导航固定底部且不被内容遮挡逻辑破坏。

#### Scenario: 查看底部导航

- **WHEN** 用户查看底部导航
- **THEN** 5 个入口均含 1 个装饰性 svg 图标（aria-hidden）与文字标签
- **AND** 选中入口为暖橙加粗，复盘/同伴为 55% 透明度弱化

#### Scenario: 切换 tab 选中态跟随

- **WHEN** 用户点击任一导航入口
- **THEN** 该入口图标与文字变暖橙加粗且 aria-current=page
- **AND** 其余入口恢复弱化色

### Requirement: 内容卡片基座

壳的内容区 SHALL 以圆角卡片承载各面板：今日焦点区与占位面板均为 rounded-3xl + 白 72% 卡底 + 暖棕 8% 描边；占位面板文案居中；内容区底部留白 SHALL 保证面板不被增高的固定导航遮挡。

#### Scenario: 查看占位面板

- **WHEN** 用户切换到进度/目标/复盘/同伴 tab
- **THEN** 占位文案位于圆角卡片容器内居中展示
- **AND** 文案内容保持「××功能即将上线」不变

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口查看今日面板
- **THEN** 焦点区卡片与主按钮完整可见，不与固定底部导航重叠