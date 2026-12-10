# Design: add-repository-layer-tests

## 1. 目标与非目标

**目标**：让 7 个派生查询生成的 SQL 第一次在真实 MySQL 上执行并被断言；让实体↔库表映射在测试期受校验。

**非目标**：不改任何业务语义；不迁既有的 8 个 `@SpringBootTest` 类；不给 `check_in` 加唯一约束；不追覆盖率数字（工具未引入，属另一决策）；**不新建测试库**（用户 2026-12-10 已定：取数检查允许碰业务库）。

## 2. 取数测试跑在哪里

### 2.1 选：直接沿用现有数据源（本机 `kuajing` 库）

用户 2026-12-10 定下口径：普通检查不连数据库，**取数检查可以例外，允许碰业务库**。因此本变更不新建库、不改连接串，只额外打开一个库表校验开关。

| 候选 | 判定 | 理由 |
| --- | --- | --- |
| **沿用现有数据源 + 事务回滚** | ✅ 选 | ① 零新依赖、零新库、零新环境变量，改动面最小；② 方言与生产完全一致，`DATETIME` 舍入、`BETWEEN` 端点、时区往返这些**正是要验的东西**；③ 复用同一个 `schema.sql`，不会出现第二份 DDL；④ 不新增前置条件（本机 MySQL 现在已是全量测试的依赖） |
| 另建独立测试库 `kuajing_test` | ❌ 不采用（原方案，用户已否决） | 隔离更彻底，但代价是多一套库要建、要维护、要写进文档，而回滚 + 独立 `user_id` 已能避开对业务行的影响；多一套库在新口径下收益不足 |
| H2 内嵌 | ❌ | 不复现 MySQL 的 `DATETIME(0)` 四舍五入（本节第 4 项那个最有价值的用例直接测不了），且需为 MySQL 方言的 `schema.sql` 转译，必然出现两份 DDL |
| Testcontainers | ❌ | 新增依赖 + 要求 Docker，单机单用户本地开发属过度设计 |
| Flyway / Liquibase | ❌ | 项目已于 2026-12-04 明确决定不引入（`database.md §2`），不重开 |

### 2.2 连接与时间语义一字不动

测试上下文继续用 `application.yml:8` 的原连接串（含 `serverTimezone=UTC`）。`database.md §1` 写明该参数会直接改变 DATETIME 的读写时刻，`§7` 又实测过 `nudge.triggered_at` 入库为 UTC（本地 09:02 → 库 01:02）——**本变更要抓的正是这个既成事实下的边界行为**，换库或换参数都会把被测对象换掉。

测试侧只额外声明一项：`spring.jpa.hibernate.ddl-auto=validate`（详见第 5 节）。生产配置保持 `none`。

### 2.3 用 `@SpringBootTest` 而不是 `@DataJpaTest`

已评估不选 `@DataJpaTest`，四条理由：它默认把数据源**替换为内嵌库**（本机 classpath 无 H2，行为不可靠；真要禁用得叠 `@AutoConfigureTestDatabase(replace = NONE)`）；它默认把 `ddl-auto` 改为 `create-drop`，会用 Hibernate 生成的表**绕过** `schema.sql`——而"库表是否与实体对得上"恰是本变更要验的对象，绕过去等于自废目标；它只加载 JPA 切片，与本仓库已有的测试形态不一致；而且在新口径下（允许连业务库）它唯一的优势——隔离——已被用户主动放弃。

因此每个取数测试类的形态：`@NoVendorKeysSpringBootTest`（来自前置变更）+ `properties = {"spring.jpa.hibernate.ddl-auto=validate"}` + `@Transactional`（回滚，保证零残留）。

**注意**：多一项 `properties` 会改变上下文缓存键，可能多起 1 个上下文。T1 要求实测记录新增上下文数与耗时变化；若超出预期，把三项属性完整对齐到与某个既有类一致以复用缓存。

### 2.4 与既有业务数据共存的安全边界

允许碰库不等于可以乱碰。四条约束把风险压住（现在 `kuajing` 库里有 3 条目标：id=1「每天背单词」已归档、9005「早上复盘」已归档、9006「每天喝一口水」active；`check_in` 0 行）：

- 造数一律用 `user_id = "repo-test-user"`：凡带 `userId` 参数的查询都传它，带 `goalId` 的用自己插入拿到的 id。这样库里已有的 `dev-user` 行**既不进入断言视野，也不被任何一条查询命中**。
- 类级 `@Transactional` 回滚；测试内**只 INSERT 自己的造数**，禁止 `UPDATE` / `DELETE` 任何既有行（`database.md §6` 的"断签不清空"底线优先）。
- 禁止用固定主键 id 造数（会撞 `data.sql` 种的 id=1 与已有业务行），也禁止断言全表行数。
- 跑前跑后对既有业务行做快照比对（见 T7），作为"确实没碰脏"的证据。

## 3. 逐查询用例清单

只断言"这批行、这个顺序"，不重复断言 Service 已经算过的业务规则。

| 查询 | 真库用例要钉的语义 | 关联的业务口径 |
| --- | --- | --- |
| `findFirstByUserIdAndStatusOrderByCreatedAtAsc` | 多条 active 时取创建**最早**那条；`archived` 不参与；别的 `user_id` 不串味 | 全站主目标口径（`backend.md §5` 明令不得另起第二套查询） |
| `findByUserIdAndStatusOrderByArchivedAtDesc` | 归档列表按 `archived_at` 倒序；`status=active` 的行不会混进来 | 目标页归档区顺序 |
| `findByGoalIdAndActualDateAndStatus` | 只认当天+指定状态；相邻日期不误命中；跨目标隔离 | 今日面板是否已打卡 |
| `findByGoalIdAndActualDate` | 单行时能取到；**同日两行时的真实行为需先观测再定契约**（见第 4 节） | 打卡是覆盖还是新增 |
| `findByGoalIdAndActualDateBetweenAndStatus` | `BETWEEN` **两端都含**（起点日与终点日的记录都必须在结果里）；状态过滤生效 | 完成率分母、热力图、趋势、提醒判定 |
| `findFirstByGoalIdAndStatusOrderByActualDateDesc` | 取实际日期最近一条而非 id 最大一条；更晚日期但状态不同时不命中 | 断签天数起点 |
| `findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` | 窗口 `[00:00:00, 23:59:59]` 与 `DATETIME(0)` 舍入的交互；同日多条取 id 最大（见第 4 节） | 提醒当天去重与"知道了" |

## 4. 三个"先观测、不预设结论"的点

这三处写成用例时**先记录实际行为**，再据结果决定要不要另立修复变更——本变更不提前把缺陷固化成契约，也不顺手改生产语义。

1. **`DATETIME(0)` 舍入越界**。已实测 MySQL 8.4.9：`23:59:59.6` → 次日 `00:00:00`（是舍入不是截断；阈值实测为 `.500`）。用例：写入 `triggered_at = 今天 23:59:59.600` 后按当天窗口查，记录能否查到。**若查不到** → 提醒会在跨零点前那 0.5 秒重复推送且关不掉，另立 `fix-*` 变更。候选修法：窗口终点用 `23:59:59.999999999`（零 DDL，但**已评估对本例可能无效**——入库值已跨日一整天，不是差半秒）或列改 `DATETIME(6)`（涉表结构须走 `ALTER`，见 `database.md §2`；**但可一次覆盖 `schema.sql` 里全部四个 `DATETIME` 列**）。⚠️ 舍入规则与列无关，`check_in.recorded_at`、`goal.created_at`、`goal.archived_at` 同形受影响（T11 审查补记，详见 `evidence/findings-for-followup.md` 第 4 项），后续变更应把四列一并纳入范围。
2. **同日两行 `check_in`**。用例：同一 `goal_id + actual_date` 插两行不同状态，调 `findByGoalIdAndActualDate`，记录实际结果（拿到其中一条 / 抛异常）。**若抛异常** → 意味着缺 `(goal_id, actual_date)` 唯一约束下"打卡"这条主路径有一个未受保护的形状，另立变更定夺（加约束 vs 查询带状态）。
3. **UTC 存储下的"当天正常打卡不算补签"**。基线 1.4 用 `recorded_at` 与 `actual_date` 的日期差判定补签，而 `recorded_at` 是 DATETIME 且入库为 UTC、`actual_date` 是无时区 DATE。用例：真实写入一条当天打卡，读回后按基线 1.4 口径判定必须为"非补签"（**这条串起了时区往返是否对称**，是本变更里最贴近用户可见结果的一条）。⚠️ 本条只能排除**时区**路径（用例固定写在凌晨 01:30）；**舍入**日界（当天最后 0.5 秒）上的同一症状本变更未覆盖、未排除，已记入 `evidence/findings-for-followup.md` 可疑点 3 与第 4 项。

## 5. 实体↔映射校验

在测试数据源的 `properties` 里把校验模式设为 `validate`（生产仍是 `none`，一字不动）。Hibernate 会在启动时核对每张表与每个列是否存在、基本类型是否兼容。

- 能抓：字段改名、列改名、表缺失、实体新增字段未进 `schema.sql`。
- **抓不到**：索引、列长度、可空性、类型精度差异（`validate` 不比这些）。所以 `check_in` 是否**真的**有唯一约束这件事仍只能靠第 4 节第 2 条用例，二者不互相替代。
- 若 `validate` 一开就报出既有不一致 → 属真实缺陷显形，如实记录并回报，**不在本变更改表**。

## 6. spec 增量与验收映射

**T11 审查后修正能力归属**：本节原拟把两条 Requirement 增到前置变更建立的 `backend-test-hermeticity` 下，但那个能力的 Purpose 声称"测试结果只由代码决定"，而本变更的取数测试**故意**依赖真实 MySQL（其结果随本机数据库版本与时区变）——直接合入会得到一份自我否定的规格。因此改为：

1. **新建能力 `backend-repository-semantics`**，承载两条 Requirement（数据访问语义有真库用例保护、实体与库表映射在测试期受校验）。
2. **`backend-test-hermeticity` 只增一条交叉引用 Scenario**（"取数语义测试是受边界约束的例外"），既有正文一字不改。

两份权威正文已落盘为本变更目录下的增量文件（归档时合入 `openspec/specs/`）：

- `specs/backend-repository-semantics/spec.md`（2 条 Requirement / 10 个具名 Scenario）
- `specs/backend-test-hermeticity/spec.md`（只增 1 个 Scenario）

Scenario 一律用**具名**格式（`#### Scenario: <名字>`）与已有规格对齐；本节早期草稿用的编号（Scenario 7–10）已废弃，对应关系见下表。

| 旧编号 | 现行 Scenario 名 | 由什么证明 |
| --- | --- | --- |
| 7 | 查询语义被真跑 | 3 个取数测试类的 12 条用例与第 3 节表格逐条对应（`evidence/t2-t4-scenario-coverage.md`），7/7 方法全覆盖且未 mock 仓储 |
| 8 | 不改动既有业务数据 | `evidence/db-snapshot-01/02/03` 逐字段一致 + `repo-test-user%` 残留 0 行（控制方与审查方各独立查库复核一次） |
| 9 | 用例能证伪 | `evidence/t5-falsification-report.md`：12 条用例 / 13 次变异无一改不红 + 还原后哈希逐字节相同 |
| 10 | 漂移即暴露 | `evidence/t6-red-validate.log`：`SchemaManagementException: missing column [no_such_column] in table [nudge]`，发生在 `entityManagerFactory` 创建阶段；还原后哈希相同、重跑绿 |

## 7. 规则修订草案（已按用户 2026-12-10 定调执行，T8）

`.qoder/rules/backend.md §6`「测试」现文：

> 测试使用随机端口，不占用 8080、不依赖真实数据库。

建议改为分层表述（保留原意，只把例外写明）：

> 测试使用随机端口，不占用 8080。Service 与 Controller 测试 SHALL NOT 依赖真实数据库（仓储用 mock）。**唯一例外**：仓储语义测试允许直接连本机业务库（与生产同一连接串与时间参数），但 SHALL 在事务内造数并回滚、SHALL NOT 以 UPDATE / DELETE 或固定主键改动既有业务行、SHALL NOT 依赖既有业务行的内容。

## 8. 一致性自检

- **YAGNI**：不建基类、不建数据工厂、不预埋"将来给多用户用的租户参数"；按用户新口径也不新建测试库（原方案的 `DB_TEST_URL` 预留配置已删除）。
- **DRY**：三个测试类各自造数，第 1、2 次重复允许照写；若第 3 个类出现同形造数，届时按规则提炼，本提案不预先抽象。
- **TDD**：本变更没有新实现，测试本身即产物。为避免"写了一堆恒绿的桩"，把证伪（Scenario 9 / 10）定为强制验收——先证明用例能红，才算覆盖。
- **`database.md`**：不改表结构，故无 `ALTER TABLE` 条目；不动 `data.sql`；不引入迁移工具；`serverTimezone=UTC` 原样沿用。
- **`api-conventions` / 前端类型**：零 DTO 与端点变化，以类型生成物无 diff 反证。

## 9. 本变更暴露、但交给后续的清单

1. 若将来要接持续集成流水线（非本机环境），需重新评估取数测试连哪套库——当时再立变更（用户 2026-12-10 的口径只针对本机开发场景）。另有一条 T11 审查指出的固有代价已写进新能力规格：`validate` 校验的是**本机既有库的实际结构**而不是"由 `schema.sql` 从零建出的库"，而项目不引入迁移工具、本地库可能与脚本长期漂移，因此校验结果可能因机器而异——这与 `backend-test-hermeticity` 防"本机绿他机红"的立法目的在 schema 这一维上存在张力，接 CI 时必须重评。
2. 依第 4 节观测结果分别定夺：`DATETIME(0)` 跳日舍入（**已确认为 schema 级问题，四个 `DATETIME` 列全受影响**，首选把列改 `DATETIME(6)` 一次解决）/ `check_in` 同日唯一约束 / `CheckInService` 查询是否补状态过滤。待修清单以 `evidence/findings-for-followup.md` 为准（四项，含 T11 审查补记的第 4 项）。
3. 覆盖率度量（jacoco）是否引入。
4. 诊断中列出的其余分支缺口（Nudge 规则阈值与星期标签、案例库损坏路径、护栏正则候选、`PlanService` 日志脱敏）——各自独立成变更，不塞进本变更。
