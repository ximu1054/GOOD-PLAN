# homepage-today-focus Specification（变更增量）

> 本增量全部为新增 Requirement，合入时追加到既有 specs/homepage-today-focus/spec.md；既有取数与文案行为不变。

## Requirements

### Requirement: 焦点区视觉层次

今日焦点区 SHALL 以圆角卡片呈现，内部按 5 级字阶形成单向视觉动线：问句 28px/600 → 目标名 20px/600（前置暖橙 target 图标）→ 锚点 chip（12px 暖橙字 + 橙 10% 底 + 全圆角，文案保持「锚点：…」）→ 分隔线 → 状态文案 14px → 打卡动作区；无并列信息干扰。

#### Scenario: 查看未完成态焦点区

- **WHEN** 用户查看有目标且未打卡的今日焦点区
- **THEN** 问句为 28px Display 级、目标名为 20px Title 级且带暖橙图标
- **AND** 锚点以 chip 样式弱化展示，状态文案为 14px
- **AND** 整体位于圆角卡片容器内

#### Scenario: 锚点文案契约不变

- **WHEN** 目标锚点非空
- **THEN** chip 内文案为「锚点：{anchor}」规格原文
- **AND** 锚点为空时不渲染 chip