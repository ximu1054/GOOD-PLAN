# 样式约定（styling-conventions）

全站视觉语言以 `openspec/specs/visual-theme/spec.md` 为准，本文件是它的执行细则。任何新增或修改的界面都受此约束，违反即视为不合规。

## 1. 三色相，不许多一色

| 角色 | 色值 | 用途 |
| --- | --- | --- |
| 奶油底 | `#F7F1E8` | 页面背景 `--background` |
| 暖橙 | `#E8703A` | 唯一强调色 `--primary`、完成态、`--destructive` |
| 暖棕 | `#3A2E26` | 文字 `--foreground`，也可作 6%–8% 透明度的描边/填充 |

- 其余颜色只能是上述三色的透明度派生或白色叠加（如 `--card: rgb(255 255 255 / 0.72)`、`--border: rgb(58 46 38 / 0.08)`）。
- 颜色只能通过 token 类使用：`bg-background`、`text-foreground`、`bg-card`、`text-primary`、`border-border`、`bg-muted` 等。
- **禁止**：第 4 个色相；绿色表示成功；红色表示失败；纯黑投影；在 `.tsx` 里写死 hex/rgb 值。

## 2. 五级字阶，封死不许加

| 级别 | 类名 | 规格 |
| --- | --- | --- |
| Display | `text-[28px]` | 28px / 600 |
| Title | `text-xl` | 20px / 600 |
| Action | `text-base` | 16px / 600 |
| Body | `text-sm` | 14px / 400 |
| Caption | `text-xs` | 12px / 400 |

- **禁止**：`text-2xl` 及以上；`text-lg`；除 `text-[28px]` 外的任意值字号。
- 字号变更需要同步检查对应字重（Display/Title/Action 为 600 语义）。

## 3. 卡片与阴影语言

- 内容面板必须复用 `src/components/PanelCard.tsx`，其基座类为：
  `rounded-3xl border border-border bg-card p-6 shadow-[0_8px_24px_rgb(58_46_38/0.05)]`
- **禁止**在各组件里复制粘贴这套类名（第三次重复前可容忍，第三次起必须用 `PanelCard`，见 DRY）。
- 阴影只用暖棕/暖橙派生，低透明度；不得使用纯黑或高对比投影。
- 圆角统一：面板 `rounded-3xl`，药丸按钮/标签 `rounded-full`，不引入第三套圆角。

## 4. 状态与反馈

- 完成态用暖橙（对勾、填充、描边），不用绿色。
- 失败反馈复用暖橙（`--destructive` 已映射暖橙），语义靠文案区分，不新增强调色。
- 动效为一次性：已有 `pop` / `check-draw` / `check-ring` 关键帧直接复用；**禁止**循环闪烁、抖动、强位移。
- 漏打卡显示为空格，不标红、不打叉。

## 5. 图标与排版

- 图标统一用 `lucide-react`，尺寸随字号级别走（默认 `h-4 w-4` / `h-5 w-5`），不用 emoji 充当图标。
- 中英混排不加空格修饰符；数字与单位之间留空格（如「3 天」）。
- 文案为事实陈述：不出现鸡汤、催促、羞辱、排名比较。

## 6. 可核查方式

改动完成后必须能通过以下检查（任一不通过即不合规）：

1. 检索 `frontend/src` 与 `index.css` 的色值，确认只有三色相及其派生；
2. 检索字号类，确认只有五级；
3. 内容面板均来自 `PanelCard` 或等价类名，阴影为暖色派生。
