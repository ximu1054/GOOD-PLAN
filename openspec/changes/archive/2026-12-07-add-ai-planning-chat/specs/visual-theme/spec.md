# visual-theme Specification（变更增量）

> 合入时以本文件对应 Requirement 全文替换 `openspec/specs/visual-theme/spec.md` 的同名 Requirement。
> **只改一条 Scenario 里的面板清单**（新增助手面板），圆角/描边/底色/阴影的定义本身不动。
> 「组件语言」Requirement 不含入口个数硬数字（上一变更已把数量收敛到 `homepage-shell` 单点维护），本变更**不改**它。其余 Requirement（色板约束、七级字阶、字体族、块级状态三件套、热力图三态视觉、展示禁令）均**不动**。

## Requirements

### Requirement: 形状与阴影

卡片 SHALL 使用 24px 圆角、1px hairline 描边、纯白卡底与 `0 2px 12px rgb(20 20 22 / 0.04)` 阴影；胶囊使用全圆角；输入框 14px 圆角；日历格 8px 圆角。底部 dock 使用 `0 8px 28px rgb(20 20 22 / 0.10)`。

#### Scenario: 查看任一内容面板

- **WHEN** 用户查看今日焦点、进度、目标、复盘或助手面板
- **THEN** 面板为 `rounded-card border border-hairline bg-card shadow-card` 白卡
- **AND** 阴影为中性色低透明度投影，不使用暖色或纯黑重投影
