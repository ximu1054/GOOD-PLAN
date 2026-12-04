# visual-theme Specification（变更增量）

> 本增量改两条 Requirement。
> 「组件语言」修正一处**早已与实现不符**的旧数字：该条写死了底部导航"含 5 个入口"，而 `rework-homepage-first-screen` 已把底栏收缩为 3 入口却未同步此处，本变更加入复盘入口后实为 4 入口。修法不是把 5 改成 4，而是**去掉入口个数**并指向 `homepage-shell` 单点维护——同一事实写在两份规格里必然再次漂移，本次即为实例。
> 「形状与阴影」只改一个 Scenario 的面板清单：原句列了"今日焦点、进度、目标或占位面板"，占位面板已由 `rework-homepage-first-screen` 删除，本变更又新增复盘面板，顺带把清单写准（不改变该 Requirement 的圆角/描边/阴影定义本身）。
> 色板、字阶、圆角、阴影、按钮语言与其余 Scenario 全部不变。合入时以本文件对应 Requirement 全文替换 `openspec/specs/visual-theme/spec.md` 中的同名 Requirement。

## Requirements

### Requirement: 组件语言

主按钮 SHALL 为近黑实心胶囊（`bg-ink text-on-ink`，高度 56px），次按钮为白底 hairline 描边胶囊；底部导航 SHALL 为浮动胶囊 dock（底部 16px 悬浮、全圆角、选中项为 ink 实心胶囊）。dock 的入口数量与清单 SHALL 以 `homepage-shell` 的「图标底部导航」Requirement 为唯一来源，本条不重复规定数字。

#### Scenario: 查看今日页主操作

- **WHEN** 用户尚未打卡
- **THEN** 主操作为近黑实心胶囊按钮，次要动作为文字按钮
- **AND** 不存在橙色实心主按钮

#### Scenario: 查看底部导航

- **WHEN** 用户切换到任意 tab
- **THEN** dock 悬浮于内容之上且左右留白，选中入口为 ink 实心胶囊
- **AND** dock 不遮挡最后一张卡片

### Requirement: 形状与阴影

卡片 SHALL 使用 24px 圆角、1px hairline 描边、纯白卡底与 `0 2px 12px rgb(20 20 22 / 0.04)` 阴影；胶囊使用全圆角；输入框 14px 圆角；日历格 8px 圆角。底部 dock 使用 `0 8px 28px rgb(20 20 22 / 0.10)`。

#### Scenario: 查看任一内容面板

- **WHEN** 用户查看今日焦点、进度、目标或复盘面板
- **THEN** 面板为 `rounded-card border border-hairline bg-card shadow-card` 白卡
- **AND** 阴影为中性色低透明度投影，不使用暖色或纯黑重投影
