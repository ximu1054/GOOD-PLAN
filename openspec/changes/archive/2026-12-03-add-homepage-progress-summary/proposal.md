# Proposal: add-homepage-progress-summary

## Why

首页第 4 单元（产品方案模块 3「断签无损热力图」的首页部分）：用"完成率 + 迷你热力图"替代 streak，让漏一天可见但不致命。依赖核查结论：goal/check_in 表、打卡写入链路、主目标选取口径、视觉规范、类型生成管道全部已交付，无前置缺口。

## What Changes

- **后端新增统计端点** `GET /api/home/stats`：返回当月完成率与逐日格子数据。口径严格沿用既有 spec：主目标 = dev-user 的 active 目标中创建最早者（照抄 homepage-today-focus「主目标选取口径」）；已打卡 = 区间内 status=done 记录按 actual_date 去重（降级计入，skipped 不计入）。
- **月度分母口径（本提案定死）**：应打卡天数 = max(目标创建日, 当月 1 日) 至今天（含两端）的天数；完成率 = 已打卡天数 / 应打卡天数，百分比四舍五入取整。未来日不计入。
- **无目标处理**：返回空统计 `{ratePercent:0, checkedDays:0, dueDays:0, days:[]}`（不引入 nullable，前端 dueDays=0 时隐藏卡片）。
- **前端新增 ProgressSummary 组件**：今日焦点区下方的圆角卡片，展示"本月完成率"大数字 + 7 列迷你热力图（两态：已打卡暖橙格 / 未打卡空格）+ "已打卡 X / 应打卡 Y 天"说明。加载失败兜底文案与焦点区一致。
- **打卡后联动刷新**：打卡成功后热力图当日格点亮（产品方案模块 2 验收项）；TodayFocus 增加 onCheckedIn 回调，App 以版本号触发 ProgressSummary 重新取数。
- **类型走 codegen**：StatsResponse 加 @Schema(requiredMode=REQUIRED)，同变更跑 npm run gen:api 生成前端类型（api-type-alignment spec 要求）。

**不做**：补签格（补签功能未实现，留给后续单元）、降级格单独着色、streak 任何展示、趋势折线、一键归队（属第 5 单元）、进度 tab 完整页（属第 7 单元）、新增表（产品方案明确复用 Goal/CheckIn）。

## Impact

- **specs**：新增能力 `homepage-progress-summary`；不修改既有 spec（主目标口径只引用不改动）。
- **代码**：backend 新增 `stats` 包（StatsService/StatsController/StatsResponse）+ 对应测试；frontend 新增 `progressApi.ts`、`ProgressSummary.tsx` + 测试，`App.tsx` 接线，`TodayFocus.tsx` 加 onCheckedIn 回调，`api-schema.d.ts` 重新生成。
- **破坏性变更**：无。既有端点与组件行为不变（TodayFocus 仅新增可选回调）。
- **风险**：① 种子目标 created_at=首启日，冒烟需临时插入历史打卡记录构造多日数据，结束后恢复种子态；② 月度口径跨月场景需单测覆盖。