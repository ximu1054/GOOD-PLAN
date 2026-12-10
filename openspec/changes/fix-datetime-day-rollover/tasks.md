# Tasks: fix-datetime-day-rollover

排序原则：先用真库用例把"跨日"这件事跑成红色（T2），再用列精度修好它（T3）；然后用现行窗口跑第二个红（T4），再改窗口语义（T5）；之后才动那些刻意刻画缺陷的旧用例。**两个 RED 都必须发生在对应修复之前**（`coding-conventions.md §3`）。

## T1 前置核对与快照基线

- [ ] 确认变更 `add-repository-layer-tests` 已验收归档，`openspec/specs/backend-repository-semantics/spec.md` 已存在（本变更的规格增量要合进它）。
- [ ] 对本机 `kuajing` 库做改前快照：四张表全字段导出 + `information_schema.COLUMNS` 的 `DATA_TYPE` / `DATETIME_PRECISION` 读数，存本变更目录 `evidence/`。
- [ ] 确认用户已确认本三件套，并已授权 design §3.2 的三条 `ALTER TABLE` 在业务库上手工执行。
- 验收：快照文件存在且含精度读数；三项前置均有明确肯定记录（缺任一项停手回报，不动库、不改代码）。

## T2 RED-1：真库用例证明"当天最后半秒写入会跨日"

- [ ] 在 `NudgeRepositoryTest` 新增用例：写入 `triggered_at = 今天 23:59:59.600`，`flush()` + `clear()` 后经仓储读回，断言读回值的**日期 = 今天**；同时用 `JdbcTemplate` 取库内字面值一并打印留档（两种读法都要，见 `database.md §7`）。
- [ ] 跑该用例，**必须是断言失败**（不是编译错误、不是环境错误），失败信息能看出"读回的是明天"。原文存 `evidence/`。
- 验收：一份 RED 日志原文 + 观测行显示库内字面值已进位。若这条用例第一次跑就是绿的，**停手回报**（说明本机库列精度或时区与假设不符），不得继续。

## T3 GREEN-1：四个时间列带上小数秒精度

- [ ] 按 design §3.1 把 `schema.sql` 四处 `DATETIME` 改为 `DATETIME(6)`（含 `goal.archived_at` 可空语义保持）。
- [ ] 按 design §3.2 逐条执行三条 `ALTER TABLE`（用户授权后手工执行，不写进任何自动脚本），再按 design §3.3 第 3 步查 `information_schema` 确认 4 列 `DATETIME_PRECISION = 6`。
- [ ] 确认 `application.yml` 的 `ddl-auto: none` 未动、连接串未动、`data.sql` 未动。
- [ ] 重跑 T2 用例转绿；重跑 `NudgeRepositoryTest` / `CheckInRepositoryTest` / `GoalRepositoryTest` 全类，确认没有因精度变化而新增失败。
- [ ] 改后快照比对：design §3.2 声称"存量行逐字不变（小数位补 `.000000`）"，用快照 diff 举证既有 3 条目标的时间值未变。
- 验收：`Tests run` 原文显示 T2 用例转绿 + 精度读数 4 行全为 6 + 业务行 diff 为空。

## T4 RED-2：真库用例证明现行"当天窗口"漏掉最后一秒

- [ ] 在 `NudgeRepositoryTest` 新增用例：造一条 `triggered_at = 今天 23:59:59.600` 的提醒，用**生产现行窗口**（`[今天 00:00:00, 今天 23:59:59]` 闭区间）查询，断言必须命中。
- [ ] 该用例只调用现有方法（**不得提前引用尚不存在的半开方法**，否则是编译错误而不是 RED）。
- [ ] 跑并留 RED 原文（应为空结果，因为值带 `.6` 大于整秒终点）。
- 验收：RED 日志原文；若此时已绿，说明 T3 的精度改动把值挪回整秒以外/以内导致误判，**如实回报实际读数**再决定断言方向。

## T5 GREEN-2：把"当天"改成半开区间

- [ ] 按 design §4 改 `NudgeRepository`：`...TriggeredAtBetween...` → `...TriggeredAtGreaterThanEqualAndTriggeredAtLessThan...`。
- [ ] 改 `NudgeService.findTodayNudge:122-125` 传参为 `[今天零点, 明天零点)`；确认调用它两处（当天去重 `check()` 与 `dismiss()`）行为随之生效，不在别处再定一份"今天"。
- [ ] 同步三处测试调用点：`NudgeRepositoryTest:87` 的 `findWithServiceWindow`、`:166` 的次日窗口对照、`NudgeServiceTest:78` 的 mock 打桩方法名。
- [ ] 在 `NudgeServiceTest` 补一条参数捕获断言，钉住"窗口终点 = 明天零点、起点 = 今天零点"（否则窗口写错时 mock 恒绿测不出来）。
- [ ] 重跑 T4 用例转绿；重跑 `nudge` 包全部测试绿。
- 验收：RED→GREEN 两份日志 + `mvn -Dtest=NudgeServiceTest,NudgeRepositoryTest test` 全绿原文 + 全仓已无旧方法名残留（grep 为 0）。

## T6 处置"刻意刻画缺陷"的旧用例（不得删、不得跳过）

- [ ] `NudgeRepositoryTest.observation2`：从"记录 MISS 现状"改为"断言 HIT 的回归护栏"，javadoc 改写为说明它曾对应缺陷 1、现由本变更修复；类注释里那句"窗口 = [00:00, 23:59:59]"同步改为半开区间描述。
- [ ] `CheckInRepositoryTest.observation5`：补上**舍入日界**一侧（写入 `recorded_at = 今天 23:59:59.600` 且 `actual_date = 今天`，断言按基线 1.4 判定为**非补签**），原时区日界用例保留。
- [ ] `GoalRepositoryTest`：补一条 `created_at` 带亚秒的写入往返用例，断言 `toLocalDate()` 仍为当天（对应缺陷 4 的起始日后移）。
- [ ] 三条都要各自跑出 RED（在修复被临时回退的前提下）或有明确证据说明其红/绿条件；不允许只留绿色断言就当覆盖。
- 验收：三处用例的最终形态 + 对应证据文件；`findings-for-followup.md` 里缺陷 1 / 4 的"待后续变更"状态有对应说明。

## T7 证伪：新用例必须能红

- [ ] 逐条"故意改坏 → 必须红 → 还原"，**改坏只发生在测试侧**：① 把期望日期从"今天"改成"明天"；② 把造数时刻从 `.600` 改成 `23:59:58.000`；③ 把窗口终点从"明天零点"改回"今天 23:59:59"。
- [ ] 每次 RED 留原文，还原后重跑为绿，并用 SHA256 证明测试文件逐字节还原。
- 验收：新用例（T2、T4、T6 共 5 条）全部有对应 RED 证据，无一条"改不红"；`src/main` 除 T5 声明的改动外零改动。

## T8 全量回归与零污染

- [ ] 后端全量：带真钥匙跑一次、子进程清钥匙跑一次，两次日志首行打印环境变量探针（PROBE），两次均 0 失败 0 错误；日志留 `evidence/`。
- [ ] 记录 `Tomcat started on port` 次数，确认没有因新属性组合拆出多余测试上下文。
- [ ] 前端全量测试 + `tsc && vite build`；`npm run gen:api` 后确认 `api-schema.d.ts` 无 diff（接口字段未变，design 已核对 `formatMonthDay` 只取日期部分）。
- [ ] 跑后再做一次业务行快照，与 T1 基线比对：行数据逐字一致，列精度为 T3 后的 6（这是本变更**唯一预期的结构差异**，须显式写明）。
- [ ] 核对测试代码仍无 `UPDATE` / `DELETE` / 固定主键造数，造数仍只用 `repo-test-user` 前缀。
- 验收：两份全量日志 + 前端日志 + 快照 diff + grep 抽查结果，全部进 `evidence/`。

## T9 文档与规格同步

- [ ] 把 design §7 的两条 Scenario 落成 `specs/homepage-nudge-card/spec.md` 与 `specs/backend-repository-semantics/spec.md` 的增量文件（本变更目录内），措辞与既有规格一致、不重复既有 Requirement 正文。
- [ ] 更新 `.qoder/rules/database.md §7`：四个时间列的类型描述改为带微秒精度，并把"无小数秒的 `DATETIME` 四舍五入"那条改为"本项目已统一用 `DATETIME(6)`，禁止新建无小数秒的时间列"。
- [ ] 更新 `AGENTS.md` 本地运行/后端描述与测试条数（359 → 实际条数）。
- [ ] 在 `add-repository-layer-tests/evidence/findings-for-followup.md` 的缺陷 1、缺陷 4 行标注"由 `fix-datetime-day-rollover` 处理，状态见该变更"；可疑点 3 的舍入路径同样标注。
- [ ] 若涉及口径记录，更新 `openspec/shared-contract-baseline.md §6` 修订行（本变更预期**不动口径**，若无必要则不加行并说明理由）。
- 验收：四处文档 diff 与规格增量文件；基线若不动则有明确一句"本变更零口径变化"。

## T10 代码审查

- [ ] 派 CodeReview 对本次全部改动做一轮（完整性 / 正确性 / 影响面一起看），重点：DDL 是否漏列、窗口改名是否有残留调用点、旧观测用例是否被偷偷删或放宽、`isBackfilled` 口径是否被顺手改动、快照纪律是否被破坏。
- [ ] 阻塞项全部修完并复跑相关测试后才进入 T11。
- 验收：审查结论原文 + 每条阻塞项的处置记录（采纳/不采纳及理由）。

## T11 归档（**待用户验收后才可执行**）

- [ ] 向用户汇报实测结果（含四个症状是否已消除、证据在哪），取得明确验收确认。
- [ ] 通过后：把规格增量合入 `openspec/specs/` 对应 spec.md，再将本目录移入 `openspec/changes/archive/2026-12-XX-fix-datetime-day-rollover/`。
- [ ] 提交本次变更（含 `schema.sql`、nudge 改动、测试、证据、文档），提交前扫描密钥与大文件。
- 验收：用户对"是否验收、可否归档"给出肯定答复。**在拿到答复前本条保持未勾选，不得自行归档或宣布完成。**

## 修订记录

- 2026-12-10 初稿：范围取自 `add-repository-layer-tests/evidence/findings-for-followup.md` 缺陷 1 + 缺陷 4 + 可疑点 3 的舍入路径；缺陷 2 拆到 `fix-checkin-same-day-uniqueness`。
