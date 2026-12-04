# 任务：补签（如实留痕）

> 每条都按 TDD：先写失败用例（RED，附真实失败输出），再改实现（GREEN），最后跑该文件全量。
> 后端先做（前端类型要等后端在线生成），前端随后。

## T1 后端：补签端点

- [x] T1.1 先写 `CheckInServiceTest` 的补签用例（扩展现有测试文件）
  - 用例：补过去某天成功（写入 `actual_date`、`recorded_at` 为今天、`is_downgraded=false`、`status=done`，且不修改其他日记录）；今天 → 400；未来 → 400；早于目标创建日 → 400；该日已有 done 记录 → 409 且不覆盖；无 active 目标 → 409
  - 验收：改实现前跑出失败，附真实输出
  - 证据：RED —— `mvn -Dtest=CheckInServiceTest test` → `Tests run: 10, Failures: 0, Errors: 10`，10 个错误均为 `The method backfill(LocalDate) is undefined for the type CheckInService` / `BackfillResponse cannot be resolved to a type`（功能未实现，非测试自身问题）
- [x] T1.2 实现 `BackfillRequest` / `BackfillResponse` / `CheckInService.backfill(date)` / `CheckInController` 的 `POST /api/home/check-in/backfill`
  - 验收：T1.1 全绿；既有打卡用例不回退
  - 注意：日期比较用同一份 `LocalDate.now()` 快照；错误信息用中文事实陈述
  - 证据：GREEN —— `mvn -Dtest="CheckInServiceTest,CheckInControllerTest" test` → `Tests run: 13, Failures: 0, Errors: 0, Skipped: 0` / `BUILD SUCCESS`（补签 6 条 + 原打卡 4 条 + 原有控制器 3 条）

## T2 后端：热力图补签标记

- [x] T2.1 先写 `StatsServiceTest` / `ProgressServiceTest` 的 `backfilled` 用例
  - 用例：当天打卡写入 → `backfilled=false`；补签写入 → 该日 `backfilled=true`；补签日计入 `checkedDays`
  - 验收：改实现前失败
  - 证据：RED —— `mvn -Dtest="StatsServiceTest,ProgressServiceTest" test` → `Tests run: 22, Failures: 0, Errors: 4`，错误原因 `The method backfilled() is undefined for the type StatsResponse.DayCell`（已核对 surefire 报告）
- [x] T2.2 `StatsResponse.DayCell` 与 `ProgressResponse.MonthDay` 各加 `backfilled`（`requiredMode = REQUIRED`），并在两个 Service 里按 `recordedAt.toLocalDate().isAfter(actualDate)` 计算
  - 验收：T2.1 全绿；既有两个 Service 的全部用例不回退
  - 证据：GREEN —— `mvn -Dtest="StatsServiceTest,ProgressServiceTest" test` → `Tests run: 22, Failures: 0, Errors: 0`；`mvn test` 全量 → `Tests run: 105, Failures: 0, Errors: 0, Skipped: 0` / `BUILD SUCCESS`（三个 ControllerTest 同步补 `backfilled` 断言）

## T3 运行验证与前端类型

- [x] T3.1 启后端，用 curl 验证真实链路
  - 步骤：`GET /api/home/stats` 记下 checkedDays 与目标创建日 → 补前一天的签 → 再取 stats 断言 checkedDays +1 且该日 `backfilled=true` → 取 `/api/home/rejoin` 确认 missedDays 相应减少 → 重复补同一天断言 409 → 补今天断言 400
  - 验收：上述断言全部符合，命令输出留作证据
  - 证据：重启后端加载新代码后实测：
    - 基线：`checkedDays=1 dueDays=4 rate=25%`，`rejoin={broken:true, missedDays:3, lastCheckInDate:2026-12-01}`
    - `POST /api/home/check-in/backfill {"date":"2026-12-03"}` → `200 {"date":"2026-12-03","backfilled":true}`
    - 补后：`checkedDays=2 dueDays=4 rate=50%`；`2026-12-03 checkedIn=true backfilled=true`、`2026-12-01 checkedIn=true backfilled=false`、`2026-12-02/12-04 checkedIn=false`
    - 补后断签：`{broken:false, missedDays:1, lastCheckInDate:2026-12-03}`（missedDays 3→1，broken 解除）
    - 重复补 12-03 → `409`；补今天 12-04 → `400`；补未来 12-05 → `400`；补早于创建日 11-24 → `400`
    - 数据准备：开发库原只有「目标今日创建 + 今日一条打卡」，无任何可补日；为验证真实链路将 goal 1 的 `created_at` 改为 2026-11-25、唯一一条 check_in 从 12-04 改为 12-01（模拟「3 天前最后一次打卡」），改动即上述基线
- [x] T3.2 `cd frontend && npm run gen:api` 重新生成 `src/lib/api-schema.d.ts`
  - 验收：生成物里 `DayCell` / `MonthDay` 含 `backfilled: boolean`，且新增 `BackfillRequest` / `BackfillResponse`；前端 `npm test` 不因类型变化报错
  - 证据：`npm run gen:api` → `openapi-typescript 7.13.0` 生成成功；生成物 L256 `BackfillRequest`、L260 `BackfillResponse`、L263/L276/L297 处 `backfilled: boolean`（DayCell / MonthDay）；随后 `npm test` → `Test Files 15 passed (15)` / `Tests 144 passed (144)`

## T4 前端 API 层

- [x] T4.1 先写 `checkinApi` 的补签用例
  - 用例：成功返回 `{ date, backfilled: true }`；400 → 抛后端给的事实文案；409 → 抛对应文案；网络失败 → 「补签失败，请重试」
  - 验收：改实现前失败
  - 证据：RED —— `npx vitest run src/lib/todayApi.test.ts` → `Tests 5 failed | 7 passed (12)`，失败原因均为 `backfillCheckIn is not a function`
  - 实现位置：补签函数放进既有 `todayApi.ts`（`checkIn` 已在此，未另建 `checkinApi.ts`，避免同一端点拆两处）
  - 与任务字面的偏差（实测得出）：后端 4xx 响应体不含文案（实测 `{"timestamp":…,"status":400,"error":"Bad Request","path":…}`），因此无法「抛后端给的文案」；按仓库既有约定（`todayApi.checkIn`、`goalsApi` 均按状态码映射）改为前端按状态码映射固定中文：400 →「这天不能补签，刷新后再试」、409 →「这天已经打过卡了，刷新后再试」
- [x] T4.2 实现 `backfillCheckIn(date)`
  - 验收：T4.1 全绿
  - 证据：GREEN —— `npx vitest run src/lib/todayApi.test.ts` → `Tests 12 passed (12)`

## T5 进度页月历补签

- [x] T5.1 先写 `ProgressPage.test.tsx` 用例
  - 用例：应打卡且未打卡的过去格可点（可访问名「补签 12 月 2 日」），今天与已打卡格不可点；点格出现确认行（「补上 12 月 2 日？补签会在日历上留下记号。」）且未发请求；点「取消」确认行消失；点「确认补签」后接口被调用一次且成功时重新取数；失败展示「补签失败，请重试」；请求中按钮为「补签中…」且禁用
  - 验收：改实现前失败
  - 证据：RED —— `npx vitest run src/components/ProgressPage.test.tsx` → `Tests 6 failed | 11 passed (17)`，失败均为找不到可访问名以「补签 …」开头的按钮
  - 实现发现：月历网格原带 `aria-hidden`，变成可点后改为 `role="group" aria-label="本月月历"`（交互控件不能包在 aria-hidden 里）
- [x] T5.2 实现月历三态 + 可点格 + 行内确认 + 补签请求与重取
  - 验收：T5.1 全绿；既有月历几何与空态用例不回退（含 SVG 断言）
  - 证据：GREEN —— `npx vitest run src/components/ProgressPage.test.tsx` → `Tests 17 passed (17)`（含既有 11 条几何/空态/骨架/重试用例）
- [x] T5.3 视觉核对
  - 验收：补签格为白底 + `ink` 描边 + `ink` 字，已打卡仍为 `bg-ink` 实格；类名仅出现 `ink`/`card`/`pill`，无新增字号
  - 证据：L141 补签格 `bg-card border border-ink text-ink`；全文件字阶去重后仅 `text-label-sm` / `text-body-md` / `text-card-title` / `text-metric`，无新增字号；颜色只用 `ink` / `card` / `pill` / `on-ink` / `muted` / `hairline` / `today-ring`
  - 注：补签格样式已在 T9 修订（空心 → 实心 + 角点），本条证据保留为当时实现记录

## T6 首页摘要补签格

- [x] T6.1 先写 `ProgressSummary.test.tsx` 用例
  - 用例：`backfilled=true` 的格子带描边样式类，与 `bg-ink` 实格不同；`backfilled=false` 的已打卡格不带描边
  - 验收：改实现前失败
  - 证据：RED —— `npx vitest run src/components/ProgressSummary.test.tsx` → `Tests 1 failed | 9 passed (10)`，失败输出 `Expected /bg-card/ Received "h-6 rounded-cell bg-ink"`（补签格仍为实心）
- [x] T6.2 实现胶囊格三态
  - 验收：T6.1 全绿；既有 9 条用例不回退
  - 证据：GREEN —— `npx vitest run src/components/ProgressSummary.test.tsx` → `Tests 10 passed (10)`
  - 注：补签格样式已在 T9 修订（空心 → 实心 + 角点），本条证据保留为当时实现记录

## T7 规格与基线同步

- [x] T7.1 `openspec/specs/homepage-checkin-action/spec.md` 加「补签端点与留痕」Requirement（含 6 个 Scenario，全文见 design 5.1）
- [x] T7.2 `openspec/specs/homepage-progress-tab/spec.md` 加「月历补签」Requirement（含 6 个 Scenario）
- [x] T7.3 `openspec/specs/homepage-progress-summary/spec.md` 在「完成率与热力图展示」下加「补签格区分」Scenario
- [x] T7.4 `openspec/specs/visual-theme/spec.md` 加「热力图三态视觉」Requirement
- [x] T7.5 `openspec/shared-contract-baseline.md` 1.4 补判定口径，版本升 v5 并在第 6 节追加修订记录
  - 验收：五份文档改完，`grep 补签` 在各文件都能命中对应段落
  - 证据：`Select-String -Pattern '补签'` 命中数 —— checkin-action 3 / progress-tab 16 / progress-summary 5 / visual-theme 4 / baseline 2（各文件命中 0 即说明未落到实处）；结构核对：checkin-action 第 50 行「Requirement: 补签端点与留痕」下挂 6 个 Scenario、progress-tab 第 119 行「Requirement: 月历补签」下挂 6 个 Scenario、visual-theme 第 114 行「Requirement: 热力图三态视觉」下挂 2 个 Scenario、progress-summary 第 66 行「Scenario: 补签格区分」、baseline 第 254 行 v5 修订记录

## T9 验收修订：补签格改为实心 + 角点

> 2026-12-04 验收时用户提出「补签格是空心的，看着像没完成」，在三个选项里选了「也是实心，角落留个小记号」。
> 规格与设计已同步修订（homepage-progress-tab / homepage-progress-summary / visual-theme + 本变更 proposal / design），规格变更已随本组任务一并交付。

- [x] T9.1 先改两处热力图用例（RED）：补签格断言为与当天打卡同为 `bg-ink` 实心底，且格内存在 `bg-on-ink` 角点元素；当天打卡格不带角点
  - 验收：改实现前失败，失败原因是「当前补签格仍为白底描边、且无角点元素」
  - 证据：RED —— `npx vitest run src/components/ProgressSummary.test.tsx src/components/ProgressPage.test.tsx` → `Tests 2 failed | 26 passed (28)`；失败输出分别为 `expected 'h-6 rounded-cell bg-card border borde…' to match /bg-ink/` 与 `expected 'flex aspect-square items-center justi…' to match /bg-ink/`
- [x] T9.2 实现：进度页月历与首页摘要的补签格改为实心 + 右上角圆点（`aria-hidden`，不挡点击、不与今日环冲突）
  - 验收：T9.1 全绿；未打卡浅灰格与未来透明格不回退
  - 证据：GREEN —— 两文件 `Tests 28 passed (28)`；全量 `npm test` → `Test Files 15 passed / Tests 157 passed`；`npm run build` → `✓ built in 1.18s`
- [x] T9.3 回归与复看：前端全量测试 + 构建；浏览器核对两处热力图（补过的日子与当天打卡一眼可辨、灰度下角点仍在），截图进 `docs/验收截图/`
  - 证据（三轮实测迭代）：
    - 6px 点：能看见但首页 24px 矮格上贴圆角，读着像「缺了个角」→ 改 8px、内缩 6px
    - 8px 点：明显好转，但仍略贴圆角 → 改 10px（最终值）
    - 10px 点：首页矮格与月历都一眼可辨；`h-6` 仍为 24px 未变形；白点四边都在格内、与数字不重叠（垂直净空 1.4px、水平 5.4px）；12-01 与今日无点，今日蓝环照常；无溢出、无红叉、无「失败」文案，控制台无报错
    - 截图：`补签-08/09`（6px 与放大）、`补签-11/12`（8px）、`补签-13/14`（10px 最终）
  - 无关观察（未改）：底部导航当前选中项在鼠标悬停时文字变成与底色同色的黑，属于旧问题，与本变更无关，另记录待后续提案

## T8 全量验收

- [x] T8.1 后端 `mvn test` 全绿
  - 验收：用例数不低于改动前，补签用例计入
  - 证据：`mvn test` → `Tests run: 105, Failures: 0, Errors: 0, Skipped: 0` / `BUILD SUCCESS`（CheckInServiceTest 10、CheckInControllerTest 3、Stats 类 24、其余不变）
- [x] T8.2 前端 `npm test` + `npm run build` 通过
  - 验收：两项均无失败
  - 发现并修正：首次 `npm run build` 报 `TS2741: Property 'backfilled' is missing` —— `App.test.tsx` 与 `progressApi.test.ts` 里的旧夹具没随新字段更新（类型变化后的必需连带，不是新职能）；补齐 `backfilled: false` 后重跑：`npm test` → `Test Files 15 passed / Tests 156 passed`；`npm run build` → `✓ built in 1.11s`
- [x] T8.3 手工核对
  - 验收：进度页点一个漏掉的格子 → 确认 → 变成空心描边格、完成率上升；首页摘要同名格子也是空心；补签后断签横幅变化符合事实
  - 证据（浏览器真实点击，截图存 `docs/验收截图/`）：
    - 补签前：首页与进度页均为 `50%` / `已打卡 2 / 应打卡 4 天`，12-02 为浅灰漏打格
    - 点 12-02 → 出现「补上 12 月 2 日？补签会在日历上留下记号。」+「确认补签」「取消」两个按钮，数据未变（符合「首次点击不写入」）
    - 点「取消」→ 确认行消失，数据仍 50%
    - 再点 12-02 → 「确认补签」→ 网络实际发出补签请求并重取其四个首页接口；结果 `75%` / `已打卡 3 / 应打卡 4 天`，12-02 变白底黑描边空心格，与 12-01 实心黑、12-04 蓝环区分清楚；再点该格已不可点，未再弹确认行
    - 首页同步：`75%` / `3 / 4`，12-02 小格同为空心描边；断签横幅两个时点都不存在（断签状态一直为未断，符合事实）
  - 遗留观察（不在本变更范围，未改代码）：月历格子多、视口矮时，确认行落在可视区下方且被底部悬浮导航遮住一部分，需手动上滑才能看清；按钮仍可点击。建议后续单独立提案处理（打开确认时自动滚到可见位置）
  - 注：本条验收时补签格尚为空心；当日验收后用户反馈空心像没完成，已在 T9 改为实心 + 角点
- [x] T8.4 视觉审计
  - 验收：补签格只使用 v2 色板，无新色相、无第 8 种字号；不出现红叉或「失败」字样
  - 证据：两处改动组件全文扫描——无 `red-`/`green-`/硬编码色值/叉号；字号去重后仅 `text-label-sm` / `text-body-md` / `text-card-title` / `text-metric` 四种既有字号；「失败」仅出现在动作失败提示文案与注释里（属 visual-theme 允许的「动作失败提示」用途），补签格与历史格上无「失败」字样；浏览器实测格色仅墨黑/白/浅灰/蓝环四种
- [x] T8.5 归档变更（**待用户验收后才可执行**）
  - 验收：用户亲自确认补签落在日历上、留痕可辨、完成率重算正确后，把能力增量合入 `openspec/specs/` 并整体移入 `openspec/changes/archive/<YYYY-MM-DD>-add-checkin-backfill/`
  - 备注：未经用户明确确认，不得自行归档
  - 证据：用户 2026-12-04 亲自跑完补签后回复「可以归档」；归档前核对——五份规格已同步（并修正 `homepage-progress-tab` 第 143 行残留的「白底 + ink 描边」旧表述），全库 `补签.{0,12}(bg-card|白底|空心)` 扫描为空；目录整体移入 `openspec/changes/archive/2026-12-04-add-checkin-backfill/`
