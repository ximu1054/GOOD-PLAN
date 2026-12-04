# 设计：视觉体系切换到 Stitch 设计稿

## 1. 设计稿事实

`stitch_check_in_app_ui_design.zip` 内为三个单文件 HTML，均使用 Tailwind 3 CDN + 内联 `tailwind.config`，共用同一份配置头与浮动胶囊底栏。

| 文件 | 页面 | 结构 |
| --- | --- | --- |
| `_1/code.html` | 今日 | Hero 焦点卡 → 紧凑归队条 → 30 天胶囊格 → Bento 两列（月完成率 / 提醒卡） |
| `_2/code.html` | 进度 | 月历热力图卡 → 8 周完成率面积趋势 |
| `_3/code.html` | 目标 | 当前目标卡 → 两步内联归档 → 新建表单 → 体检预警 / 降级 → 异常态 → 已归档 |

设计稿顶部有「状态预览」切换器（正常 / 加载中 / 异常 / 空），属设计自查控件，不进入产品。

## 2. 色板对照

| 语义 | v1 | v2 | 说明 |
| --- | --- | --- | --- |
| 页面底 | `#F7F1E8` 奶油 | `#F6F6F8` canvas | 冷暖反转 |
| 卡底 | `rgb(255 255 255 / 0.72)` | `#FFFFFF` card | 去透明 |
| 主文字 | `#3A2E26` 暖棕 | `#141416` ink | 中性近黑 |
| 次要文字 | 暖棕 60% | `#52525B` muted | 中性灰 |
| 强调 | `#E8703A` 暖橙 | 无橙色；ink 实心为主 | 强调靠对比不靠色相 |
| 描边 | 暖棕 8% | `#E6E6EB` hairline | 中性 hairline |
| 语义色 | 无（失败复用暖橙） | success `#ECFDF5/#15803D`、error `#FEF2F2/#B91C1C`、warn `#FFFBEB/#92400E` | 仅用于徽章、表单错误、体检预警 |
| 今日 | 暖橙 | `#2563EB` today-ring | 只用于今日格描边 |
| 品牌点 | 无 | `#EF4444` dot-accent | 只用于标题旁 2px 圆点 |

## 3. Token 映射（Tailwind 4）

设计稿的 `tailwind.config.extend` 转为 `index.css`：

- `:root` 存原始值：`--canvas`、`--card`、`--ink`、`--on-ink`、`--muted`、`--pill`、`--hairline`、`--success-tint`、`--success-ink`、`--error-tint`、`--error-ink`、`--warn-tint`、`--warn-ink`、`--today-ring`、`--dot-accent`
- `@theme inline` 映射为 `--color-*`，同时注册 `--font-headline/body/mono`、`--text-hero/metric/card-title/body-md/label-lg/label-sm/mono-sm`（带 line-height / letter-spacing / font-weight）、`--radius-card/pill/cell/input`、`--shadow-card/dock`
- shadcn 兼容层保留：`--background` 指向 canvas、`--foreground` 指向 ink、`--card` 指向白、`--primary` 指向 ink、`--border` 指向 hairline、`--destructive` 指向 error-ink；`--accent`/`--muted` 用 pill 派生

组件一律用语义类：`bg-canvas`、`text-ink`、`text-muted`、`border-hairline`、`rounded-card`、`shadow-card`、`text-hero`、`font-headline`。

## 4. 字体取舍

| 方案 | 取舍 |
| --- | --- |
| Google Fonts CDN | 需要外网，构建与离线预览不可靠；vite 打包不含字体 |
| `@fontsource` 本地包（采用） | 随构建打包，离线可用；仅拉丁字形，体积可控 |
| 引入中文字体包 | 体积增加数 MB，与当前 MVP 不匹配；本轮不做 |

中文因此回落系统字体（PingFang / 微软雅黑），视觉上只有英文与数字变化。这是本方案的已知差异，已写入 proposal 的 Out of Scope。

## 5. 组件语言

- 卡片：`rounded-card border border-hairline bg-card p-5 shadow-card`，由 `PanelCard` 统一提供；改用 `cn()` 合并类名
- 胶囊：`rounded-pill`，用于元信息、徽章、dock 选中态、主按钮
- 主按钮：`bg-ink text-on-ink` 高度 56px；次按钮：`bg-card border border-hairline text-ink` 高度 40px
- 输入框：`rounded-input border border-hairline bg-card`，聚焦环用 ink 派生
- 格：`rounded-cell` 8px，月历格与 30 天胶囊格共用
- 图标：继续 lucide-react，线宽 1.8，尺寸 20/22

## 6. 页面与状态

- 今日：Hero 卡承载目标名（28px）、元信息胶囊（周期 / 锚点）、主 CTA（打卡 / 已打卡）；紧凑归队条仅断签出现且点击只滚动；30 天胶囊格今日带 today-ring；月完成率与提醒卡**纵向堆叠**——不做设计稿的并排 Bento：`NudgeCard` 无命中时返回 null，并排会留下半宽空洞
- 进度：月历周一起始、7 列、未来格虚线、今日 today-ring；趋势为 SVG 面积 + 折线，网格线只有 0/50/100%，禁止第二条指标轴
- 目标：进行中徽章用 success；归档为两步内联确认（点「归档」→ 原地出现「确认归档 / 取消」）；表单带取消；体检失败显示 warn 提示并提供「跳过体检直接创建」

## 7. 展示禁令（沿用，不得因改版放宽）

- 不展示连续天数 / streak
- 漏打卡为浅灰胶囊，无红叉、无标红
- 断签不清零
- 文案只陈述事实，不催促不羞辱
- 趋势纵轴只有完成率

## 8. 已知风险

- 浮动 dock 与 `pb-28` 需要重新校准，避免卡片被遮挡
- 全量 token 替换会牵动所有组件的隐式样式，需要逐组件回归
- 样式断言集中在 3 个测试文件共 14 处，需按新类名更新
