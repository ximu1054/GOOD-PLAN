# 任务：视觉体系切换到 Stitch 设计稿

## T1 规范与 token

- [x] T1.1 重写 `openspec/specs/visual-theme/spec.md` 为 v2（色板约束、七级字阶、形状与阴影、组件语言、展示禁令引用）
  - 验收：spec 中不再出现 `#F7F1E8`、`#E8703A`、`#3A2E26`、五级字阶表述
- [x] T1.2 替换 `frontend/src/index.css` 的 `:root` 与 `@theme inline`
  - 验收：含 15 个 v2 色 token、3 组字体、7 级字阶、4 档圆角、2 档阴影；不含旧色值
- [x] T1.3 安装并接入 `@fontsource` 三款字体
  - 验收：`main.tsx` 引入字重；`npm run build` 后产物含字体文件
- [x] T1.4 `ui/button.tsx` 增加 `pill` 主按钮与 `pill-outline` 次按钮变体
  - 验收：新变体渲染 `bg-ink text-on-ink rounded-pill` 与白底 hairline；旧变体行为不变
- [x] T1.5 `PanelCard` 改为 `rounded-card border border-hairline bg-card p-5 shadow-card` 并用 `cn()` 合并
  - 验收：调用方传入的 `p-*` 能覆盖默认内边距；`App.test.tsx` 占位面板断言更新

## T2 壳与 dock

- [x] T2.1 `App.tsx` 头部改品牌字 28px + 红点 + 日期 mono 胶囊；main 改 `px-4 pt-2 pb-28 gap-3.5`
  - 验收：390x844 下三块内容不被 dock 遮挡；日期使用 `font-mono tabular-nums`
- [x] T2.2 `BottomNav` 改浮动胶囊 dock
  - 验收：底部 16px 悬浮、`rounded-pill shadow-dock`、选中项为 ink 实心胶囊、`aria-current` 保留
- [x] T2.3 更新 `App.test.tsx` 相关断言并跑通
  - 验收：`npm test` 绿

## T3 今日页

- [x] T3.1 `TodayFocus` 改 Hero 焦点卡（目标名 28px、元信息胶囊、ink 胶囊主 CTA）
  - 验收：未打卡显示主 CTA；已打卡显示完成态且保留动效类；三种周期文案不变
- [x] T3.2 `RejoinBanner` 改紧凑归队条
  - 验收：仅在断签时出现；点击只滚动不请求；文案保持"断签不清零"
- [x] T3.3 `ProgressSummary` 改 30 天胶囊格
  - 验收：今日格带 today-ring；漏打格为 `bg-pill` 无红叉；未来格虚线；仍不出现连续天数
- [x] T3.4 `NudgeCard` 改新卡片语言并补进行中/失败反馈（H3）
  - 验收：请求进行中按钮禁用；失败显示错误文案；本地隐藏标记不因打卡重置而复活
- [x] T3.5 更新 `TodayFocus` / `RejoinBanner` / `ProgressSummary` / `NudgeCard` 测试断言
  - 验收：四个测试文件全绿

## T4 进度页

- [x] T4.1 `ProgressPage` 月历卡改圆角方胶囊、周一起始、今日蓝环、未来虚线
  - 验收：7 列对齐、当月每日显示日期数字；非应打卡日透明底、未来日虚线描边
- [x] T4.2 趋势改面积图（SVG 面积 + 折线 + 0/50/100% 三条网格）
  - 验收：纵轴只有完成率；无第二条指标轴
- [x] T4.3 更新 `ProgressPage.test.tsx`
  - 验收：`bg-primary` / `bg-secondary` 等旧断言替换为 v2 类名，测试绿

## T5 目标页

- [x] T5.1 目标卡改新卡语言并加进行中徽章
  - 验收：徽章用 success 色，状态语义不变
- [x] T5.2 归档改两步内联确认
  - 验收：一次点击只出确认，二次点击才提交；取消可回到原状
- [x] T5.3 新建表单改新输入框语言并补取消按钮（H2）
  - 验收：取消后表单收起、输入清空；不再只能靠底部导航离开
- [x] T5.4 体检失败提供跳过路径（H1）；预警用 warn 色
  - 验收：体检失败时出现"跳过体检直接创建"按钮，点击可直接创建成功
- [x] T5.5 更新 `GoalsTab.test.tsx`
  - 验收：新增 H1/H2 相关用例，全绿

## T6 验收

- [x] T6.1 `npm test` 全绿
  - 证据：12 个测试文件 / 115 个用例通过
- [x] T6.2 `npm run build` 通过
  - 证据：`✓ built in 1.10s`，字体产物已生成
- [x] T6.3 色板与字阶审计：源码不含旧色值，字号只出现 7 级
  - 证据：硬编码 hex 仅存在于 `index.css` 的 15 个 v2 token；`text-xs/sm/base/lg/xl/2xl` 命中 0 处
- [x] T6.4 展示禁令复核：无 streak、漏打无红叉、文案无催促
  - 证据：全部测试文件中 `连续|streak` 断言均为"不存在"方向
- [x] T6.5 双视口截图（390x844 / 1440x900）与设计稿逐块对照
  - 证据：`docs/验收截图/v2/` 下 A1–A3（移动）与 B1–B3（桌面）六张
- [x] T6.6 归档变更并同步 `openspec/specs/visual-theme/spec.md`
  - 证据：`openspec/changes/archive/2026-12-04-restyle-stitch-visual-system/`
