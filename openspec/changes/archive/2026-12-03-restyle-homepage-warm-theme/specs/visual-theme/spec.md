# visual-theme Specification（变更增量·新能力）

## Purpose

全站视觉语言：温暖治愈系 3 色相体系与 5 级字阶，约束所有首页单元的用色与字号，保证"简单可读、温暖不刺眼"的产品调性。

## Requirements

### Requirement: 三色相约束

全站 SHALL 只使用 3 种色相：奶油底 `#F7F1E8`、暖橙 `#E8703A`（唯一强调色）、暖棕 `#3A2E26`（文字）；其余颜色均为这三色的透明度派生或白色叠加，不引入第 4 色相。

#### Scenario: 主题 token 审计

- **WHEN** 检查 index.css 全部颜色 token
- **THEN** 每个 token 为 #F7F1E8 / #E8703A / #3A2E26 之一、其透明度派生、或白色叠加
- **AND** 不存在灰阶 oklch 残留或红/绿等其他色相

#### Scenario: 完成态与失败态用色

- **WHEN** 展示打卡完成态或打卡失败反馈
- **THEN** 完成态使用暖橙（不用绿色）
- **AND** 失败反馈复用暖橙（--destructive 映射），语义靠文案区分

### Requirement: 五级字阶

全站字号 SHALL 封死为 5 级：28px/600（Display）、20px/600（Title）、16px/600（Action）、14px/400（Body）、12px/400（Caption），不允许第 6 种字号。

#### Scenario: 字号审计

- **WHEN** grep 前端源码全部字号类
- **THEN** 仅出现 text-[28px]、text-xl、text-base、text-sm、text-xs 五种
- **AND** 任意值字号仅 text-[28px]，无 text-2xl 及以上

### Requirement: 卡片与阴影语言

内容面板 SHALL 以圆角卡片呈现：rounded-3xl、暖棕 8% 描边、白 72% 卡底（--card）、柔和低透明度阴影；阴影颜色为暖棕或暖橙派生，不用纯黑投影。

#### Scenario: 查看任一内容面板

- **WHEN** 用户查看今日焦点区或占位面板
- **THEN** 面板为圆角卡片容器（rounded-3xl + bg-card + border）
- **AND** 阴影为暖色派生的柔和投影