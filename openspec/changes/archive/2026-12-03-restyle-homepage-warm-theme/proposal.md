# Proposal: restyle-homepage-warm-theme

## Why

首页三个功能单元（壳 / 今日焦点 / 一键打卡）行为已固化，但视觉仍是"线框级"：shadcn 默认中性灰主题（primary≈纯黑）、无品牌头部、焦点区纯文字堆叠、底部导航纯文字无图标。与"归队"温暖反放弃的产品调性不符，重点（打卡状态 + 打卡按钮）不突出。

用户已通过 Canvas 设计稿（`guidui-today-redesign.canvas.tsx`，温暖治愈系）确认视觉方向，并给出硬约束：**色彩 ≤3 种色相、字号严格 5 级字阶、突出打卡状态与主按钮、完成动画、底部 tab 带图标**。本变更把设计稿落地为生产视觉层，**文案与行为契约零改动**。

## What Changes

- **主题 token 换色**（`index.css`）：灰色 oklch 全套替换为 3 色相派生体系——奶油底 `#F7F1E8`、暖橙 `#E8703A`（唯一强调色）、暖棕 `#3A2E26`（文字）；其余 token 均为这三色的透明度派生；新增 `--card`（白 72%）供卡片使用；`--destructive` 映射为暖橙（遵守 ≤3 色相，失败语义靠文案区分）。
- **品牌栏**（`App.tsx`）：内容区上方新增「归队」品牌名（16px/600）+ 客户端本地日期（12px 弱化，格式 `M月D日 · 周X`）。
- **内容卡片基座**（`App.tsx` / `TodayFocus.tsx`）：焦点区与占位面板统一圆角卡片（rounded-3xl、border、柔和阴影）；占位面板居中排版。
- **焦点区视觉层次**（`TodayFocus.tsx`）：问句 28px/600 → 目标名 20px/600（带暖橙 target 图标）→ 锚点 chip（12px 暖橙字 + 橙 10% 底 + 全圆角，**文案保持「锚点：…」规格原文**）→ 分隔线 → 状态 14px → 主按钮；5 级字阶全站封死（28/20/16/14/12）。
- **主按钮视觉升级**：56px 高（h-14）、通栏、圆角 16（rounded-2xl）、暖橙底奶油字、柔和投影；仍是全页唯一强动作。降级入口保持 `text-xs` 弱化小字（测试断言保留）。
- **完成态升级**：按钮区替换为 72px 对勾圆环图形（描边动画 450ms + 圆环脉冲 600ms，均一次性 forwards）+ 完成文案 20px 暖橙（保留 `animate-[pop_300ms_ease-out]` 弹入，测试断言保留）；降级完成文案不变。
- **图标底部导航**（`BottomNav.tsx`）：新增依赖 `lucide-react`，5 个 tab 升级为「图标 22px（strokeWidth 1.8）+ 文字 12px」双层结构（Sun / ChartNoAxesColumn / Target / BookOpen / Users）；选中态暖橙加粗（沿用 aria-current）；占位 tab 透明度 60%→55%；导航增高至 h-16，内容区底部留白同步加大防遮挡。
- **动效 keyframes**：`index.css` 保留 `pop`，新增 `check-draw`、`check-ring` 两个一次性 keyframes；不引入动画库。

**不做**：暗色模式、主题切换器、动画库、任何 API/DTO/文案/交互行为改动、补签或后续单元功能。

## Impact

- **specs**：
  - 新增能力 `visual-theme`（3 色相约束、5 级字阶、派生色与完成态用色规则）；
  - `homepage-shell` 新增 3 条 Requirement（品牌栏、图标底部导航、内容卡片基座）；
  - `homepage-today-focus` 新增 1 条 Requirement（焦点区视觉层次）；
  - `homepage-checkin-action` 修订 2 条：「唯一打卡主按钮」补充视觉规格；「单一打卡动效」更名并修订为「一次性完成动效」（对勾描边 + 圆环脉冲 + 文案弹入的组合，均一次播放、无循环、无弹窗音效）。
- **代码**：仅 `frontend/`——`src/index.css`、`src/App.tsx`、`src/components/BottomNav.tsx`、`src/components/TodayFocus.tsx`、`src/App.test.tsx`、`src/components/TodayFocus.test.tsx`；新增依赖 `lucide-react`。
- **破坏性变更**：无。API 与 DTO 零改动（不触发前后端类型对齐流程）；全部既有文案、aria-current、跨 tab 行为不变；既有 28 个测试断言（含 `text-xs`、`animate-`）保持绿，新增 8 个视觉契约用例。
- **风险**：① 导航增高可能重新引入遮挡——tasks 含移动视口遮挡核对；② 失败反馈色由红改暖橙——属 3 色相约束下的知情取舍，文案「打卡失败，请重试」不变。