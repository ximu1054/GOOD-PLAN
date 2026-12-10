# Tasks: add-repository-layer-tests

**前置**：`fix-backend-test-env-coupling` 已实现并验证（本变更的测试类要用它建立的 `@NoVendorKeysSpringBootTest`，否则新测试会继续继承环境耦合）。

排序原则：先证明测试数据源这条路走得通（T1），再逐仓储补语义用例（T2–T4），再做证伪验证——**用例不能红就不算覆盖**（T5–T6），然后核对零污染（T7），最后才是规则、文档、回归、把关、归档。

## T1 打开库表校验并验证这条路走得通

- [ ] 写一个临时探针类（跑通后删除，不留在仓库）：`@NoVendorKeysSpringBootTest` + `properties = {"spring.jpa.hibernate.ddl-auto=validate"}` + `@Transactional`，注入 `GoalRepository` 并做一次 `save` + `findById`（用 `repo-test-user`）。
- [ ] 确认四件事：① 上下文能起来且 `validate` 通过（实体与现有四张表对得上）；② 自增主键可用（不写固定 id）；③ `@Transactional` 确实回滚——探针结束后查不到自己插的那行；④ 时间往返一致（写入时间与读回时间差多少，记录下来，供 T3 用例 5 与 T4 用例 2 当参照）。
- 验收：探针 1 条用例绿且②③④均有输出作证；探针文件已删除（`git status` 干净）。若 `validate` 一开就报出库表不一致，**停手如实回报**，不得自行改 `schema.sql`、改实体字段或退回 `none` 绕过。
- 证据栏：探针运行输出 + 回滚复查结果 + 时间差读数。

## T2 `goal/GoalRepositoryTest`：主目标与归档列表口径

- [ ] 用例 1：同 `user_id` 下三条 `active`（创建时间不同）+ 一条 `archived`，断言 `findFirstByUserIdAndStatusOrderByCreatedAtAsc` 取到创建**最早**那条 active。
- [ ] 用例 2：另一 `user_id` 有一条更早的 active，断言不串味。
- [ ] 用例 3：两条 `archived`（`archived_at` 不同）+ 一条 `active`，断言 `findByUserIdAndStatusOrderByArchivedAtDesc` 按 `archived_at` 倒序返回两条且不含 active。
- [ ] 造数一律 `user_id = "repo-test-user"`、不写固定主键、类级 `@Transactional`。
- 验收：三条绿；用例只断言"取哪条 / 什么顺序"，不重复断言 Service 层已验过的业务规则。

## T3 `checkin/CheckInRepositoryTest`：完成率与热力图取数地基

- [ ] 用例 1：目标下三天各一条 `done` + 一天 `skipped`，断言 `findByGoalIdAndActualDateBetweenAndStatus` 的结果**含起点日也含终点日**、且不含 `skipped`。
- [ ] 用例 2：两个目标同一天各一条，断言按 `goalId` 隔离。
- [ ] 用例 3：`findByGoalIdAndActualDateAndStatus` 只认指定日期的指定状态，相邻日不误命中。
- [ ] 用例 4：`findFirstByGoalIdAndStatusOrderByActualDateDesc` 在"id 大但日期早"与"id 小但日期晚"并存时，取**日期最近**那条（把排序键钉死）。
- [ ] 观测用例 5（不预设结论）：真实写入一条"今天"的打卡，读回后按基线 1.4 口径（`recorded_at` 的日期晚于 `actual_date` 才算补签）判定必须为**非补签**；把 `recorded_at` 入库值与读回值一并记录。
- 验收：四条语义用例绿；观测用例 5 的判定结果与实际行为一致，若暴露出"当天打卡被判成补签"则**如实回报并另立变更**，不在本变更改判定逻辑。

## T4 `nudge/NudgeRepositoryTest`：提醒去重窗口

- [ ] 用例 1：同日三条 `nudge`（id 递增）+ 次日一条，断言 `findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` 返回**同日 id 最大**那条，且不取到次日的行。
- [ ] 观测用例 2（不预设结论）：写入 `triggered_at = 今天 23:59:59.600`，按 `NudgeService` 现有窗口 `[今天 00:00:00, 今天 23:59:59]` 查询，记录能否命中。已知 MySQL 8.4.9 会把该值舍入为次日 `00:00:00`（本机实测）。
- [ ] 顺带断言 `user_settings(id=1)` 的 `nudge_enabled` 能写入并读回（该列映射目前无任何测试经过）。
- 验收：用例 1 绿；用例 2 有明确记录（命中/不命中都算完成，关键是留证据）；若为"不命中"，写入本变更目录的观测记录并在 T12 前回报，**不在本变更改窗口或改表结构**。

## T5 证伪：每条用例必须能红（对应 Scenario 9）

- [ ] 逐条做"故意改坏 → 必须变红 → 还原"：改坏对象包括查询参数边界（把 `Between` 的端点外移一天）、排序方向（`Asc`↔`Desc`）、状态值（`done`↔`skipped`）、以及把 `user_id` 传错。
- [ ] 每次改坏都跑对应用例并留 RED 原文，还原后重跑为绿。
- 验收：T2–T4 全部 10 条用例都有对应 RED 证据；**任何一条改不红，视为无效覆盖，必须加强断言后重做**（不许删用例来"通过"）。
- 证据栏：改坏点清单 + 每条的 RED 输出摘要 + 还原确认。

## T6 映射校验生效性（对应 Scenario 10）

- [ ] 临时把某个实体的字段名或 `@Table`/列映射改坏，确认测试上下文启动失败并给出可读原因；还原。
- [ ] 确认生产 `application.yml` 的 `ddl-auto: none` 未被改动（`git diff` 为空）。
- 验收：一次红 + 一次还原绿 + 生产配置零改动证据。

## T7 与既有业务数据共存的安全核对（对应 Scenario 8）

- [ ] 跑取数测试**前**，对库里已有业务行做快照（四张表全字段导出存本变更目录），跑完再导一次。
- [ ] 两次比对必须逐字一致；并核对用例自己造的行已全部消失（按 `repo-test-user` 与自己插入拿到的 goalId 查，应为 0 行）。
- [ ] 抽查 diff：确认测试代码里没有 `UPDATE` / `DELETE` 语句、没有写死的主键 id。
- 验收：快照逐字一致 + 造数零残留 + 上述 diff 抽查为空。不一致就是真碰脏了业务数据，**必须回 T2–T4 修到干净才能继续**，不得只记录了事。

## T8 规则修订（⚠️ 必须先拿到用户确认）

- [ ] 按 design 第 7 节的草案改 `.qoder/rules/backend.md §6`，把"不依赖真实数据库"改成分层表述并写明唯一例外与三条边界（事务回滚、不改动既有行、不依赖既有行内容）。用户 2026-12-10 已定调；执行前仍把新文字给用户看一眼确认无误。
- 验收：**未获用户点头前本条不执行、不勾选**；改后在同一次提交里于本文件证据栏记录用户答复原文。

## T9 文档同步

- [ ] `AGENTS.md`「本地运行」的数据库段加一行：取数语义测试直连本机 `kuajing` 库，只在自己的事务内造数并回滚，不改动已有业务记录；其余测试仍不依赖数据库。
- 验收：文档与实际行为一致，不留下需要手工准备数据库的隐含要求（新口径下本就无需建库）。

## T10 全量回归

- [ ] `mvn test` 全绿，用例总数 ≥ 前置变更后的基线（新增 10+ 条）；记录新增的 Spring 上下文数量与总耗时变化（design 2.3 要求新增 ≤ 1 个上下文）。
- [ ] 前端 `npm test` + `npm run build` 全绿；`npm run gen:api` 产物与仓库快照零 diff（反证契约确实没动）。
- 验收：三处输出留档；若上下文数或耗时明显超预期，回到 T1 把属性对齐某个既有类以复用缓存。

## T11 代码审查

- [ ] 交 code-reviewer 审查，重点四条：① 有没有为了变绿而放宽断言；② 观测类用例是否被偷偷写成了"固化现状"；③ 造数是否真的与既有业务行隔离（独立 `user_id` + 回滚，没碰别人数据）；④ 连接串与 `serverTimezone=UTC` 有没有被"顺手改规范"。
- 验收：阻塞项清零；发现阻塞项回对应 T 条重做并重跑 T5 / T10。

## T12 归档（⚠️ 待用户验收确认后才可执行）

- [ ] 先把 `backend-test-hermeticity` 的两条增量 Requirement（design 第 6 节正文）合入 `openspec/specs/backend-test-hermeticity/spec.md`；把本变更目录的 spec 增量文件一并落盘留档。
- [ ] 基线 `shared-contract-baseline.md` 第 6 节记一行修订（1.5 / 1.7 / 1.8 不动，理由：零新端点、零新 schema、零口径变化）。
- [ ] 整目录移入 `openspec/changes/archive/<YYYY-MM-DD>-add-repository-layer-tests/`。
- 验收：T8 规则修订与 T12 都必须先拿到用户肯定答复；未确认前保持未勾选。
- 备注：T3 / T4 若暴露出真实缺陷，归档说明里必须列出"已回报、待后续变更处理"的条目清单，不得写成"已解决"。
