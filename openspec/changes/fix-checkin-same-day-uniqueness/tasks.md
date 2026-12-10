# Tasks: fix-checkin-same-day-uniqueness

排序原则：先查重确认零成本时机（T1），再让真库用例把"能插第二行"跑成红色（T2），然后才加约束（T3）；是否做 Service 幂等兜底取决于用户对 design §4 的拍板（T4/T5）。**RED 必须先于修复**（`coding-conventions.md §3`）。

**分支声明**：T4 与 T5 仅在用户采纳 design §4 **方案②** 时执行；若选方案①，删除这两条并在修订记录注明原因（不留空条目）。

## T1 前置核对与改前快照

- [ ] 确认 `fix-datetime-day-rollover` 已完成（两者同改 `schema.sql` 与 `CheckInRepositoryTest.java`，必须串行），且变更二已验收归档、`openspec/specs/backend-repository-semantics/spec.md` 已存在。
- [ ] 执行 design §3.2 第一步的查重 SELECT，原文留 `evidence/`，确认为 0 行。**若非 0 行：停手回报，不动库、不改代码**，把重复清单交用户定夺。
- [ ] 对四张表做改前快照（全字段导出 + `information_schema.STATISTICS` 索引清单）。
- [ ] 确认用户已确认本三件套，并已授权 design §3.2 的 `ALTER TABLE` 在业务库上手工执行。
- 验收：查重结果、索引快照、两项确认记录齐备；缺任一项停手。

## T2 RED-1：真库用例证明"同日第二行现在插得进去"

- [ ] 在 `CheckInRepositoryTest` 新增用例：同一 `goal_id + actual_date` 先 `saveAndFlush` 一行，再 `saveAndFlush` 第二行，断言第二次必须抛 `DataIntegrityViolationException`；随后用 `JdbcTemplate` 断言该 `(goal_id, actual_date)` 在库里只有 1 行。
- [ ] 沿用家规：`@NoVendorKeysSpringBootTest` + `@TestPropertySource(DDL_VALIDATE)` + 类级 `@Transactional`，造数只用 `repo-test-user` 前缀，不写固定主键、不写 `UPDATE` / `DELETE`；**冲突之后该用例内不再做需要写库的断言**（事务已被标记 rollback-only）。
- [ ] 跑并留 RED 原文（当前无约束 → 第二行插入成功 → 断言失败；**不能是编译错误或环境错误**）。
- 验收：RED 日志原文。若第一次跑就是绿的，说明库里已有人手工加过约束，**如实回报索引快照**再继续，不得跳过 RED 直接宣布完成。

## T3 GREEN-1：把不变量写进表结构

- [ ] 按 design §3.1 改 `schema.sql`：`check_in` 的 `INDEX idx_check_in_goal_date` 替换为 `UNIQUE KEY uk_check_in_goal_date`。
- [ ] 按 design §3.2 第二步手工执行那条 `ALTER TABLE`（用户授权后执行，**不写进任何自动脚本**），第三步查 `information_schema.STATISTICS` 确认只有 `PRIMARY` 与 `uk_check_in_goal_date`（`NON_UNIQUE = 0`），旧索引已不存在。
- [ ] 确认 `application.yml` 未动（`ddl-auto: none`、连接串）、`data.sql` 未动、四张表没有任何行被增删改（快照 diff 为空，`check_in` 仍为 0 行）。
- [ ] 重跑 T2 用例转绿；重跑 `CheckInRepositoryTest` 全类（`observation6` 的改写在 T6，本条先如实记录它此刻的状态）。
- 验收：GREEN 日志 + 索引读数 + 快照 diff 为空。

## T4 RED-2：打卡在冲突时必须自愈（仅方案②）

- [ ] 在 `CheckInServiceTest` 写用例：mock `findByGoalIdAndActualDate` 首次返回 empty、`save` 首次抛 `DataIntegrityViolationException`、再次 `findByGoalIdAndActualDate` 返回已存在的那行、第二次 `save` 正常 → 断言 `checkIn()` **不抛异常**且返回视图 `checked = true`、`downgraded` 与本次入参一致。
- [ ] 跑并确认 RED 原因是"当前实现直接把异常抛出"，不是打桩形状写错。留原文。
- 验收：RED 日志原文（方案① 时本条删除并记修订）。

## T5 GREEN-2：`checkIn()` 的冲突兜底（仅方案②）

- [ ] 按 design §4 的最小形状实现（`try/catch` + 重取该行 + `orElseThrow(() -> raced)` + 覆盖后 `save`），**只动 `checkIn()`**，不动 `backfill()`、不加方法、不加字段。
- [ ] 重跑 T4 用例转绿；跑 `checkin` 包全部测试绿（含 `CheckInApiTest` 既有期望，确认没有任何用例因此需要放宽）。
- 验收：RED→GREEN 两份日志 + `checkin` 包全绿原文。

## T6 改写"只记录现状"的观测用例（不得删、不得跳过）

- [ ] `CheckInRepositoryTest.observation6`：造同日两行的做法已不再可能，改写为——先插一行，再尝试 `saveAndFlush` 第二行并断言被唯一约束拒绝；保留原有的日志留档风格；javadoc 说明"本用例对应缺陷 2，原为刻画『同日两行时取单条查询抛异常』，现由唯一约束从源头排除该形状"。
- [ ] 顺带断言 `findByGoalIdAndActualDate` 在约束下稳定返回那唯一一行（把"`Optional` 返回类型现在是安全的"钉住）。
- [ ] 更新 `add-repository-layer-tests/evidence/findings-for-followup.md` 中缺陷 2 的状态为"由 `fix-checkin-same-day-uniqueness` 处理"（验收前不写"已解决"）。
- 验收：改写后的用例绿 + javadoc 已更新 + 缺陷状态已标注。

## T7 证伪：新用例必须能红

- [ ] 逐条"故意改坏 → 必须红 → 还原"，**改坏只发生在测试侧**：
  1. 把第二行的 `actualDate` 改成"次日" → 必须**不再**抛唯一冲突（证明异常确实来自约束而不是别的错）；
  2. 把断言的异常类型从 `DataIntegrityViolationException` 换成别的 → 必须红；
  3. 方案② 的服务用例把 mock 的 `save` 改成不抛异常 → 必须红。
- [ ] 每次 RED 留原文，还原后重跑为绿，并用 SHA256 证明测试文件逐字节还原。
- 验收：T2/T4/T6 新用例全部有对应 RED 证据，无一条"改不红"；`src/main` 除 T5 声明的改动外零改动。

## T8 全量回归与零污染

- [ ] 后端全量：带真钥匙跑一次、子进程清钥匙跑一次，两次日志首行打印 PROBE，两次均 0 失败 0 错误；日志留 `evidence/`。
- [ ] 记录 `Tomcat started on port` 次数，确认没有因新属性组合拆出多余测试上下文。
- [ ] 前端全量测试 + `tsc && vite build`；`npm run gen:api` 后确认 `api-schema.d.ts` 无 diff（零接口变化）。
- [ ] 跑后再做一次业务行快照并与 T1 比对：行数据逐字一致，`check_in` 仍 0 行；索引清单为 T3 后的形态（本变更唯一预期的结构差异，须显式写明）。
- [ ] 核对测试代码仍无 `UPDATE` / `DELETE` / 固定主键造数，造数仍只用 `repo-test-user` 前缀。
- 验收：两份全量日志 + 前端日志 + 快照 diff + grep 抽查，全部进 `evidence/`。

## T9 文档与规格同步

- [ ] 把 design §6 的 Scenario 落成 `specs/homepage-checkin-action/spec.md` 与 `specs/backend-repository-semantics/spec.md` 的增量文件（本变更目录内）；方案① 时不写"幂等"那条。
- [ ] 更新 `.qoder/rules/database.md`：`§4` 表结构说明、`§5` 补唯一索引命名约定（`uk_<表>_<列组合>`）。
- [ ] 更新 `AGENTS.md` 后端描述与测试条数（359 → 实际条数）。
- [ ] 若涉及口径记录，更新 `openspec/shared-contract-baseline.md §6`；本变更预期**零口径变化**，若无必要则不加行并写明理由。
- 验收：文档 diff 与规格增量文件齐备；基线不动时有明确一句"本变更零口径变化"。

## T10 代码审查

- [ ] 派 CodeReview 对本次全部改动做一轮（完整性 / 正确性 / 影响面一起看），重点：约束是否漏在 `schema.sql`、旧索引是否被误留、冲突兜底是否吞掉了不该吞的异常、`backfill()` 是否被顺手改动、观测用例是否被偷偷放宽、快照纪律是否被破坏。
- [ ] 阻塞项全部修完并复跑相关测试后才进入 T11。
- 验收：审查结论原文 + 每条阻塞项的处置记录（采纳 / 不采纳及理由）。

## T11 归档（**待用户验收后才可执行**）

- [ ] 向用户汇报实测结果（约束是否生效、并发重复打卡表现、证据在哪），取得明确验收确认。
- [ ] 通过后：把规格增量合入 `openspec/specs/` 对应 spec.md，再将本目录移入 `openspec/changes/archive/2026-12-XX-fix-checkin-same-day-uniqueness/`。
- [ ] 提交本次变更（含 `schema.sql`、可能的 `CheckInService` 改动、测试、证据、文档），提交前扫描密钥与大文件。
- 验收：用户对"是否验收、可否归档"给出肯定答复。**在拿到答复前本条保持未勾选，不得自行归档或宣布完成。**

## 修订记录

- 2026-12-10 初稿：范围取自 `add-repository-layer-tests/evidence/findings-for-followup.md` 缺陷 2；与 `fix-datetime-day-rollover` 串行。
