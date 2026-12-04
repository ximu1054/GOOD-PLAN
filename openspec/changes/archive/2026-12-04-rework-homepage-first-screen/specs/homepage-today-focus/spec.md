# homepage-today-focus Specification（变更增量）

> 本增量修改四条 Requirement：「展示问句与主目标名称」「今日完成态展示」「无目标引导」「焦点区视觉层次」。
> 合入时以本文件对应 Requirement 全文替换 `openspec/specs/homepage-today-focus/spec.md` 中的同名 Requirement。
> 其余 Requirement（查询端点、主目标选取口径、今日状态口径、表结构与种子、锚点提示按有无展示、块级四态）不改动。
> 口径关联：打卡动作与两个入口的规格归属 `homepage-checkin-action`（见该能力同批增量），本文件只描述"展示什么"。

## Requirements

### Requirement: 展示问句与主目标名称

焦点区 SHALL 在未完成态展示问句「今天完成了吗？」与主目标名称，不展示任何连续天数（streak）。完成态不再展示问句（避免与「今日已完成」并列）。

#### Scenario: 有进行中目标且未打卡

- **WHEN** 用户打开今日面板且存在进行中目标、today.checkedIn=false
- **THEN** 展示问句与主目标名称
- **AND** 页面不出现 streak/连续天数数字

#### Scenario: 有进行中目标且已打卡

- **WHEN** today.checkedIn=true
- **THEN** 展示主目标名称，不展示问句

### Requirement: 今日完成态展示

焦点区 SHALL 区分展示三种今日完成态，且同一状态只用一处表述：完成态不并列展示问句与状态徽章。

#### Scenario: 今日未打卡

- **WHEN** today.checkedIn=false
- **THEN** 展示问句「今天完成了吗？」与打卡动作区
- **AND** 不展示独立的「今天还没完成」状态文案行（状态由问句与可用动作表达，不重复一次）

#### Scenario: 今日已完成

- **WHEN** today.checkedIn=true 且 downgraded=false
- **THEN** 展示「今日已完成」
- **AND** 不展示问句「今天完成了吗？」，也不展示「已完成」徽章

#### Scenario: 今日降级完成

- **WHEN** today.checkedIn=true 且 downgraded=true
- **THEN** 展示「今日已完成 · 最小动作」
- **AND** 同样不展示问句与徽章

### Requirement: 无目标引导

无进行中目标时，焦点区 SHALL 先展示一句产品定位说明「归队：把一件事变成每天的小动作。」（`text-card-title text-ink`，不超过 20 字），再展示定稿引导句「还没有进行中的目标，先创建一个小到不可能失败的目标吧。」与「去创建目标」入口，点击切换到目标 tab；「创建」为该动作的唯一用词。定位说明只陈述产品是什么，SHALL 不含催促、羞辱或鸡汤措辞，不引入新的取数请求。

#### Scenario: 无进行中目标

- **WHEN** 用户打开今日面板且 goal 为 null
- **THEN** 依次展示定位说明、引导句与「去创建目标」按钮
- **AND** 不展示问句/目标名/完成态

#### Scenario: 首次打开不面对大片空白

- **WHEN** 新用户首次打开应用（无目标）
- **THEN** 焦点卡内至少有两行文字说明"这是什么"与"下一步做什么"
- **AND** 定位说明位于引导句之前

#### Scenario: 点击去创建目标

- **WHEN** 用户点击「去创建目标」
- **THEN** 切换到目标 tab，底部导航「目标」变为选中态

### Requirement: 焦点区视觉层次

今日焦点区 SHALL 以卡片呈现，内部按 visual-theme v2 字阶形成单向动线：小标签「今天完成了吗？」`text-label-sm`（仅未完成态出现）→ 目标名 `text-hero`（`font-headline`）→ 锚点胶囊（`rounded-pill` + `bg-pill` + `text-label-sm`，前置 target 图标，文案保持「锚点：…」）→ 1px 分隔线 → 打卡动作区（主按钮 + 降级入口两个通栏胶囊，见 `homepage-checkin-action`）；无并列信息干扰，同一事实不在一处以上重复表述。

#### Scenario: 查看未完成态焦点区

- **WHEN** 用户查看有目标且未打卡的今日焦点区
- **THEN** 目标名为 `text-hero`（28/34 700）主标题、小标签为 `text-label-sm` 副级
- **AND** 锚点以胶囊样式弱化展示
- **AND** 整体位于 `rounded-card` 卡片容器内

#### Scenario: 完成态焦点区

- **WHEN** 用户查看有目标且已打卡的今日焦点区
- **THEN** 分隔线以下为对勾图形 + 一句结论（`text-card-title`）
- **AND** 卡片内不出现问句、徽章、打卡入口

#### Scenario: 锚点文案契约不变

- **WHEN** 目标锚点非空
- **THEN** chip 内文案为「锚点：{anchor}」规格原文
- **AND** 锚点为空时不渲染 chip
