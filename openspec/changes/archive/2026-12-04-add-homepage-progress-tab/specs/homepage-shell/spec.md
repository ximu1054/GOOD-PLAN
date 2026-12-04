# homepage-shell Specification（变更增量）

> 仅修改「内容卡片基座」下「查看占位面板」Scenario 的 tab 枚举（去掉"进度"与"目标"：进度由 `homepage-progress-tab` 承载，目标由 `add-homepage-goals-tab` 承载，最终只剩「复盘/同伴」）；Requirement 正文与复盘/同伴占位要求不动（shared-contract-baseline 4.1）。进度页自身的卡片基座由新能力 `homepage-progress-tab` 的「视觉约束」Requirement 约束，不改壳的 Requirement 正文。

## Requirements

### Requirement: 内容卡片基座

壳的内容区 SHALL 以圆角卡片承载各面板：今日焦点区与占位面板均为 rounded-3xl + 白 72% 卡底 + 暖棕 8% 描边；占位面板文案居中；内容区底部留白 SHALL 保证面板不被增高的固定导航遮挡。

#### Scenario: 查看占位面板（修改）

- **WHEN** 用户切换到复盘/同伴 tab
- **THEN** 占位文案位于圆角卡片容器内居中展示
- **AND** 文案内容保持「××功能即将上线」不变
