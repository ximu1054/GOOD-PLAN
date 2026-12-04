# Tasks: add-homepage-checkin-action

- [x] 1. 后端 RED：写入行为测试先行
  - 新建 `CheckInServiceTest`（Mockito：新记录字段正确 / 降级标记传递 / 当日已有记录更新同一条不新建 / 无目标抛 409）与 `CheckInControllerTest`（@WebMvcTest：POST → 200 + 今日状态 JSON；409 场景）；建 Service/Controller/Request 空骨架保证失败为断言失败。
  - 验收：`mvn test` 新增用例全部失败且原因均为功能未实现（非编译错误）。

- [x] 2. 后端 GREEN：写入端点实现
  - 实现 CheckInService（主目标选取 + find-then-update 覆盖语义）、CheckInController、CheckInRequest；CheckInRepository 增 `findByGoalIdAndActualDate`。
  - 验收：`mvn test` 全绿（含既有 10 个用例）。

- [x] 3. 后端运行验证：真实 MySQL 上的覆盖语义
  - 重启后端加载新代码；curl POST `{downgraded:false}` → GET today 返回 checkedIn=true；再 POST `{downgraded:true}` → downgraded=true；查库当日记录行数=1（覆盖不重复计次）；无目标场景由测试覆盖。
  - 验收：curl + SQL 计数输出为证据；验证后 DELETE 当日记录恢复种子初始态。

- [x] 4. 前端 RED：打卡行为测试先行
  - `todayApi.test.ts` 增 checkIn 用例（stub fetch：URL/POST/body 正确、解析响应、非 2xx 抛错）；`TodayFocus.test.tsx` 增用例（vi.mock：主按钮点击调 checkIn(false) 且完成态更新按钮消失 / 降级入口调 checkIn(true) 显示最小动作标记 / 记录中禁用 / 失败文案可重试 / 已完成无打卡入口 / 完成态动效类）；`App.test.tsx` 增跨 tab 用例（打卡成功→切进度→切回今日→重新取数仍已完成）；checkIn 空骨架。
  - 验收：`npm test` 新增用例全部失败且原因均为功能未实现；既有用例保持绿。

- [x] 5. 前端 GREEN：实现打卡交互
  - 实现 todayApi.checkIn（真实 POST）；TodayFocus 加主按钮/降级入口/记录中/失败态/成功更新；index.css 加 pop keyframe。
  - 验收：`npm test` 全绿；`npm run build` 通过。

- [x] 6. REFACTOR：绿色保护下清理
  - 检查无 spec 外功能（无成功弹窗/连环动效）、无内联样式；按需重构并重跑。
  - 验收：`mvn test`、`npm test`、`npm run build` 全部通过；grep 证据。

- [x] 7. 端到端运行验证与规格核对
  - 前后端运行，移动视口（约 390x844）：主按钮完整可见不被底部导航遮挡；点主按钮 → 完成态「今日已完成」出现（带动效）、主按钮与降级入口消失；切到进度再切回今日 → 完成态保持；清当日记录刷新 → 点降级入口 → 「今日已完成 · 最小动作」；截图留证存入变更目录。
  - 验收：spec 各 Scenario 与可见行为一致（记录中/失败/409 变体由测试证据覆盖）；验证后恢复种子初始态（DELETE 当日记录）。