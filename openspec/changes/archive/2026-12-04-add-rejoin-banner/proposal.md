# Proposal: add-rejoin-banner

## Why

首页第 5 单元（产品方案模块 3「断签无损热力图」的归队部分 + 主流程场景 B）：断签后用户最需要的是"回来不丢脸、不用重走设置"。当前漏打卡只有热力图空格一个被动提示，没有任何主动的归队入口。依赖核查：goal 状态与打卡记录（U2/U3）、热力图口径（U4）、壳布局、视觉规范、类型管道全部就绪，无前置缺口。

## What Changes

- **断签判定口径（本提案定死，经用户确认阈值）**：截至今天连续漏 ≥2 天 = 断签（今天未打卡且昨天也未打卡；连续漏天数从最近一次 done 记录次日数到今天，从未打卡则从目标创建日数起；创建日之前与未来日不算漏）。阈值取"连续漏 2 天"：漏 1 天由热力图空格与后续 U6 轻推覆盖，横幅是更强的干预，递进出现。
- **后端新增归队判定端点** `GET /api/home/rejoin`：返回 `{ broken, missedDays, lastCheckInDate }`；主目标选取沿用 homepage-today-focus 口径；无目标返回 `{broken:false, missedDays:0, lastCheckInDate:null}`。
- **最小归队方案（不引入 goal 状态转换）**：goal 全程保持 active——"断签"只是查询层判定，数据无损天然成立；"目标恢复 active"在单用户 MVP 中表现为"断签期间目标与数据不变，打卡即归队"。不新增表、不改 goal.status、不修订 U2 主目标口径。
- **前端 RejoinBanner 横幅**：broken=true 时在今日焦点区上方渲染——文案「断签不清零，进度都还在」+「已断签 N 天 · 随时归队」（无羞辱、无连续天数 glorify）+ 按钮「一键归队」。
- **归队行为**：点击「一键归队」平滑滚动到今日焦点区引导打卡（不重配参数、不删任何数据）；打卡成功后 today/stats/rejoin 联动刷新，broken 自动变 false，横幅消失。
- **取数失败静默降级**：横幅属增强组件，rejoin 取数失败时不渲染、不显示错误文案（主面板兜底文案不受影响）。
- **类型走 codegen**：lastCheckInDate 为可空字符串（@Schema nullable=true + requiredMode=REQUIRED，同 GoalView.anchor 先例），同变更跑 npm run gen:api。

**不做**：goal broken 状态与状态转换、归队动作持久化记录（归队邀请去重属 U6 Nudge 表）、补签、降级格着色、streak 展示、进度 tab 完整页（U7）。

## Impact

- **specs**：新增能力 `homepage-rejoin-banner`；不修改既有 spec（引用 U2 主目标口径与 U3 打卡判定，不改动）。
- **代码**：backend 新增 `rejoin` 包（RejoinService/RejoinController/RejoinResponse）+ CheckInRepository 加 1 个查询方法 + 测试；frontend 新增 `rejoinApi.ts`、`RejoinBanner.tsx` + 测试，`App.tsx` 接线（ref 滚动 + refreshKey 复用），`api-schema.d.ts` 重新生成。
- **破坏性变更**：无。既有端点与组件行为不变（App 接线为增量）。
- **风险**：① 冒烟需构造断签数据（回拨 created_at + 清近两日打卡），结束恢复种子态；② "今天未打卡也算漏 1 天"的口径使当日未打卡且昨日未打卡即触发横幅——与产品场景 B（漏一天次日干预）一致，需在单测中固定该语义。