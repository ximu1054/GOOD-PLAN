# Tasks: add-homepage-progress-summary

- [x] 1. **RED 后端统计口径**：新增 StatsServiceTest（Mockito：月中创建/跨月取交集/创建日=今天/降级计入/同日去重/skipped 不计/无目标空统计/四舍五入）与 StatsControllerTest（@WebMvcTest：GET /api/home/stats 200 + JSON 契约）；建 StatsService/StatsController/StatsResponse 骨架（返回空统计）。运行 mvn test：新用例断言失败，既有用例保持绿。
- [x] 2. **GREEN 后端实现**：CheckInRepository 加 findByGoalIdAndActualDateBetweenAndStatus；StatsService 按 design 口径实现（主目标选取照抄 TodayService 调用）；StatsResponse 全字段 @Schema(requiredMode=REQUIRED)。运行 mvn test：全部用例绿。
- [x] 3. **运行验证 + 类型生成**：重启后端；curl /api/home/stats 核对空库口径（种子目标 dueDays≥1、days 逐日、ratePercent 一致）；npm run gen:api 重新生成 api-schema.d.ts，核对含 StatsResponse/DayCell 且字段必 present。
- [x] 4. **RED 前端展示**：新增 progressApi.test.ts（取数/非 2xx 抛错）与 ProgressSummary.test.tsx（百分比与说明行渲染/两态格子数/无目标隐藏/失败兜底/refreshKey 变化重新取数）；建骨架。运行 npm test：新用例失败，既有 36 用例保持绿。
- [x] 5. **GREEN 前端实现与联动**：实现 progressApi（StatsData 别名引用生成类型）与 ProgressSummary（视觉走既有 token）；App 接线 statsVersion；TodayFocus 加可选 onCheckedIn 回调并在打卡成功后调用。运行 npm test 全绿 + npm run build 通过。
- [x] 6. **REFACTOR 与审计**：grep 确认无手写后端字段接口、字号仅 5 级、颜色无新色相；重跑 mvn test + npm test + build 三套全绿。
- [x] 7. **端到端冒烟**：临时把种子目标 created_at 回拨至当月 1 日并插入数条历史 done 记录（含 1 条降级）→ 浏览器打开 5173 验证完成率数字与热力图两态格子 → 点主按钮打卡 → 当日格点亮、完成率更新 → 壳层验收（≤480px 视口：进度卡片完整可见不被固定导航遮挡、内容区独立滚动、进度 tab 占位文案仍为「进度功能即将上线」）→ 恢复种子态（删临时记录、created_at 还原、当日打卡清除、GET today checkedIn=false）；截图 progress-smoke.png 存变更目录。