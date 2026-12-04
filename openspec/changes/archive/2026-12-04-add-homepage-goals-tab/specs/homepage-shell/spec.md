# homepage-shell Specification（变更增量）

> 本增量**只修改**既有 Requirement「内容卡片基座」的 Scenario「查看占位面板」：从占位 tab 列表中移除「目标」（目标 tab 改由 `homepage-goals-tab` 承载真实内容）；同时移除「进度」——进度 tab 由在途变更 `add-homepage-progress-tab` 承载真实内容，最终占位只剩复盘/同伴。
> Requirement 正文、Scenario「移动视口无遮挡」、Requirement「复盘与同伴为弱化占位入口」均不改动（共享契约基线 4.1）。合入时以本文件对应 Requirement 替换既有文本。
> 对 U7 的顺序无关性：若 U7 先合入（WHEN 为「目标/复盘/同伴」），本增量再合入后收敛为「复盘/同伴」；若本增量先合入，后续 U7 合入同一文本，结果一致且幂等。

## Requirements

### Requirement: 内容卡片基座

壳的内容区 SHALL 以圆角卡片承载各面板：今日焦点区与占位面板均为 rounded-3xl + 白 72% 卡底 + 暖棕 8% 描边；占位面板文案居中；内容区底部留白 SHALL 保证面板不被增高的固定导航遮挡。

#### Scenario: 查看占位面板

- **WHEN** 用户切换到复盘/同伴 tab
- **THEN** 占位文案位于圆角卡片容器内居中展示
- **AND** 文案内容保持「××功能即将上线」不变

#### Scenario: 移动视口无遮挡

- **WHEN** 用户在宽度 ≤480px 视口查看今日面板
- **THEN** 焦点区卡片与主按钮完整可见，不与固定底部导航重叠
