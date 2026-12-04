# Tasks: add-homepage-today-focus

- [x] 1. 后端 RED：查询行为测试先行
  - 新建 `TodayServiceTest`（Mockito mock Repository：多个 active 取 created_at 最早 / 无 active 返回 null / 今日无记录、done、done+降级、skipped 不计入）与 `TodayControllerTest`（@WebMvcTest：200 + JSON 契约结构，有目标 / goal null）；建 Service/Controller 空骨架保证失败为断言失败。
  - 验收：`mvn test` 运行，新增用例全部失败且原因均为功能未实现（非编译/导入错误）。

- [x] 2. 后端 GREEN：两表 + 种子 + 端点实现
  - 实现 Goal/CheckIn 实体与 Repository、TodayService、TodayController、TodayResponse DTO；新建 schema.sql（CREATE TABLE IF NOT EXISTS）与 data.sql（INSERT IGNORE 种子目标）；application.yml 增 `spring.sql.init.mode: always`；顺带修正 pom.xml 旧定位 description。
  - 验收：`mvn test` 全绿（含既有 HealthControllerTest）；grep 证明 pom 无旧定位文案。

- [x] 3. 后端运行验证：真实 MySQL 上的建表与种子
  - 确认/创建本地库 `kuajing`；`mvn spring-boot:run` 启动；`curl http://localhost:8080/api/home/today` 返回种子目标 JSON（goal.title=每天背单词、anchor=吃完早饭、checkedIn=false、downgraded=false）；重启一次验证脚本幂等（不重复插入、不报错）。
  - 验收：两次启动 + curl 输出为证据。

- [x] 4. 前端 RED：焦点区与数据模块测试先行
  - 新建 `todayApi.test.ts`（stub fetch：请求 /api/home/today / 解析响应 / 非 2xx 抛错）、`TodayFocus.test.tsx`（vi.mock 变体：问句+目标名无 streak / 锚点有无 / 三种完成态 / 无目标引导+回调 / 失败文案 / 无打卡按钮）；更新 `App.test.tsx`（默认今日展示焦点区、无目标点「去定个目标」切目标 tab）；建 todayApi/TodayFocus 空骨架。
  - 验收：`npm test` 新增/更新用例全部失败且原因均为功能未实现；既有壳测试保持绿。

- [x] 5. 前端 GREEN：实现焦点区并接线
  - 实现 todayApi（真实 fetch）、TodayFocus（取数/问句/目标名/锚点/完成态/无目标引导/失败文案），App 今日面板接入 onGoToGoals。
  - 验收：`npm test` 全绿；`npm run build` 通过。

- [x] 6. REFACTOR：绿色保护下清理
  - 检查今日面板无占位文案残留、无内联样式、无 spec 外功能；按需重构并重跑。
  - 验收：`mvn test`、`npm test`、`npm run build` 全部通过；grep 证据。

- [x] 7. 端到端运行验证与规格核对
  - 后端 + 前端同时运行，移动视口（约 390x844）核对：今日面板展示问句/目标名/锚点/未完成态（数据来自真实 API，可在 Network 面板确认 /api/home/today 请求）；无打卡按钮；停掉后端刷新可见失败文案；截图留证存入变更目录。
  - 验收：spec 各 Scenario 与可见行为一致（无目标/已完成/降级变体由测试证据覆盖）。