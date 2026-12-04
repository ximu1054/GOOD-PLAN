# 视觉体系切换到 Stitch 设计稿

## Why

用户提供了 `stitch_check_in_app_ui_design.zip`，内含重新设计的今日 / 进度 / 目标三个页面。新稿与现行 `visual-theme` v1 的约定正面冲突：

- v1 要求全站只用奶油底 `#F7F1E8`、暖橙 `#E8703A`、暖棕 `#3A2E26` 三色相；新稿用冷灰底 `#F6F6F8`、纯白卡、近黑字，并引入蓝色今日环、红色品牌点、绿 / 红 / 琥珀语义色
- v1 要求五级字阶；新稿是七级（新增 26px metric 与 14px label-lg，去掉 20px）
- v1 要求通栏底栏；新稿是浮动胶囊 dock

不修订规范的话，新页面会被现有规则判为违规，后续每个变更都要重新解释例外。同期 `docs/交互现状梳理.md` 记录的三条阻断级问题（H1 体检失败阻断创建、H2 表单无草稿无取消、H3 提醒卡动作无反馈）也在这次改版的同一批文件里，顺手修掉。

## What Changes

1. **重写 `openspec/specs/visual-theme/spec.md` 为 v2**：色板表、七级字阶、形状与阴影、组件语言、展示禁令沿用。
2. **前端 token 全量替换**：`index.css` 的 `:root` 与 `@theme inline` 改为 v2 色板，新增字体、字阶、圆角、阴影语义变量；退出旧的奶油 / 暖橙 / 暖棕。
3. **引入三款拉丁字体**：Plus Jakarta Sans（标题）、Inter（正文）、JetBrains Mono（数字），以 `@fontsource` 本地依赖安装，不走 CDN。中文回落系统字体。
4. **改造三个页面与全局壳**：今日（Hero 焦点卡 / 紧凑归队条 / 30 天胶囊格 / 月完成率与提醒卡纵向堆叠）、进度（月历卡 / 8 周面积趋势）、目标（目标卡 / 两步内联归档 / 表单 / 体检预警与降级）、壳（品牌字 + 日期胶囊 + 浮动 dock）。
5. **修掉三条阻断级交互问题**：H1 体检失败提供跳过路径、H2 表单补取消、H3 提醒卡两个动作补进行中与失败反馈。
6. **同步测试**：现有 14 处样式断言按新规范更新，行为断言不动。

## Impact

- 规格：`openspec/specs/visual-theme/spec.md` 重写；`openspec/specs/homepage-*.spec.md` 中若写死旧类名或字号，同批修订
- 代码：`frontend/src/index.css`、`main.tsx`、`App.tsx`、`components/` 下 6 个业务组件与 2 个基础组件、`components/ui/button.tsx`、`package.json`
- 测试：`App.test.tsx`、`TodayFocus.test.tsx`、`ProgressPage.test.tsx` 等样式断言更新；新增状态覆盖断言（加载 / 异常 / 空）
- 依赖：新增 3 个 `@fontsource` 包
- 不涉及后端、数据库、接口契约

## Out of Scope

- 不引入中文字体包
- 不引入设计稿中的 base64 插图与 Material Symbols
- 不实施设计稿顶部的「状态预览」切换器
- 不改动复盘 / 同伴两个占位 tab 的功能范围
