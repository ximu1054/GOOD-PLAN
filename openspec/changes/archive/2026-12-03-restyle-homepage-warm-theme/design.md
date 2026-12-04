# Design: restyle-homepage-warm-theme

## 方案总述

纯视觉层重设计：换 token、加品牌栏与卡片基座、焦点区字阶层次、完成态对勾动画、图标导航。行为与文案契约零改动，jsdom 测试钉住"结构/类名语义"，真实配色与动画由浏览器移动视口核对（jsdom 不计算样式）。

## 1. 主题 token 映射（index.css）

| token | 现值（灰） | 新值 | 说明 |
| --- | --- | --- | --- |
| --background | oklch 白 | `#F7F1E8` | 奶油底 |
| --foreground | oklch 近黑 | `#3A2E26` | 暖棕文字 |
| --primary / --primary-foreground | 黑 / 白 | `#E8703A` / `#F7F1E8` | 暖橙主色 + 奶油字 |
| --card / --card-foreground | **不存在，新增** | `rgb(255 255 255 / 0.72)` / `#3A2E26` | 卡片白 72% 叠加（同色相派生） |
| --muted-foreground | oklch 灰 | `rgb(58 46 38 / 0.6)` | 暖棕 60% |
| --muted / --secondary | oklch 浅灰 | `rgb(58 46 38 / 0.06)` | 暖棕 6% |
| --accent / --accent-foreground | 浅灰 / 黑 | `rgb(232 112 58 / 0.1)` / `#3A2E26` | 橙 10% tint（chip / ghost hover） |
| --destructive | oklch 红 | `#E8703A` | **知情取舍**：≤3 色相约束下失败反馈复用暖橙，语义靠文案 |
| --border / --input | oklch 灰 | `rgb(58 46 38 / 0.08)` | 暖棕 8% 线 |
| --ring | oklch 灰 | `rgb(232 112 58 / 0.5)` | 橙 50% 焦点环 |

`@theme inline` 映射同步补 `--color-card` / `--color-card-foreground`。不新增当前用不到的 token（YAGNI）。

## 2. 字阶映射（5 级封死）

| 级 | px/字重/行高 | Tailwind 类 | 用途 |
| --- | --- | --- | --- |
| Display | 28/600/1.3 | `text-[28px] font-semibold leading-[1.3]` | 问句 |
| Title | 20/600/1.3 | `text-xl font-semibold leading-[1.3]` | 目标名、完成文案 |
| Action | 16/600/1.4 | `text-base font-semibold` | 主按钮、品牌名 |
| Body | 14/400/1.5 | `text-sm` | 状态、占位、失败文案 |
| Caption | 12/400/1.4 | `text-xs` | chip、降级入口、导航、日期 |

审计方式（REFACTOR 任务）：grep 任意值字号只允许 `text-[28px]`；禁止 `text-2xl` 及以上与第 6 种字号。图标尺寸（22/20/72px）不属于字阶约束。

## 3. 组件结构

- **App**：`header`（px-5 pt-4 pb-2，flex justify-between：归队 / 日期）+ `main`（px-5 pt-2 **pb-20**，导航增高后的防遮挡留白）+ BottomNav。日期取客户端 `new Date()`，格式 `` `${m}月${d}日 · 周${'日一二三四五六'[day]}` ``，无 API 依赖；测试用正则断言（不引 fake timers）。
- **占位面板**：`div rounded-3xl border border-border bg-card px-6 py-12 text-center text-sm text-muted-foreground`，文案不变。
- **TodayFocus**：外层 `section rounded-3xl border border-border bg-card p-6 shadow-[0_8px_24px_rgb(58_46_38/0.05)]` 包裹全部状态（加载/失败/无目标/有目标）。有目标态内部：问句 → 目标行（lucide Target 20px 暖橙 + 目标名 text-xl）→ 锚点 chip（`text-xs text-primary bg-accent rounded-full px-2.5 py-1`，**文案保持「锚点：{anchor}」**，设计稿「锚点 · …」为稿内简写不采纳）→ 分隔线（`h-px bg-border my-4.5`）→ 状态/完成态 → 按钮区。
- **完成态**：居中块 = 72px svg（`role="img" aria-label="已完成对勾"` 供测试与无障碍；圆 fill accent、stroke primary；对勾 path strokeDasharray/Offset=48 + `animate-[check-draw_450ms_120ms_ease-out_forwards]`；外圈 span `animate-[check-ring_600ms_ease-out_forwards]`）+ 完成文案 `text-xl font-semibold text-primary animate-[pop_300ms_ease-out]`（**pop 类保留，既有测试断言依赖**）。
- **主按钮**：Button 默认 variant + `h-14 w-full rounded-2xl text-base font-semibold shadow-[0_6px_16px_rgb(232_112_58/0.3)]`；记录中/失败逻辑不变。降级入口类名不变（`text-xs text-muted-foreground`，断言依赖）。
- **BottomNav**：容器 `bg-card`（白 72%）+ border-t；Button `h-16 flex-1 flex-col gap-0.5 rounded-none text-xs`，内嵌 lucide 图标 `size={22} strokeWidth={1.8} aria-hidden`（装饰性，文字已提供 accessible name）+ 文字 span；占位 `opacity-55`；选中态沿用 `font-semibold text-primary` + aria-current。

## 4. 关键取舍

- **lucide-react vs 手绘 svg**：选 lucide-react（shadcn 生态默认、tree-shaking、5 图标体积可控）；strokeWidth 1.8 对齐设计稿线稿风格。不引动画库（3 个 keyframes 手写足够）。
- **完成动效组合 vs 规格"单一动效"**：设计稿为对勾描边+圆环脉冲+文案弹入三件**同时触发、各播放一次**的组合反馈，无循环/弹窗/音效，符合"低干预"本意；规格条款更名修订为「一次性完成动效」并写明组合清单，归档时替换旧条款。
- **测试策略**：jsdom 断言结构与类名语义（卡片类、28px 类、h-14、rounded-2xl、chip 类、svg role=img、导航 svg 数量、品牌栏文案/日期正则）；真实色值/阴影/动画观感由任务 6 浏览器截图对照设计稿核对。不写计算样式断言（jsdom 不支持）。
- **导航增高遮挡**：h-12→h-16（+16px），main pb-16→pb-20（+16px）抵消；任务 6 几何核对主按钮 bottom < 导航 top。

## 5. 涉及模块

仅 frontend：index.css / App.tsx / BottomNav.tsx / TodayFocus.tsx + 两个测试文件；package.json 增 lucide-react。backend、openspec 既有行为规格零改动（除上述条款修订）。