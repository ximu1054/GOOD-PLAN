# Proposal: add-repository-layer-tests

## Why

后端有 7 个数据库查询方法，**一条都没有真正在数据库上跑过**。

不是"测得浅"，是这一层被整体跳过了。三层防线各自都"合规"，合起来留出一个洞：

- Service 单测把仓储换成假的。见 `goal/GoalServiceTest.java:30` 的 `mock(GoalRepository.class)`——21 条用例验的是"Service 拿到数据后怎么算"，不是"数据库到底能不能给出这些数据"。
- 8 个 `@SpringBootTest` 端点测试**也**把仓储换成了 mock。见 `review/ReviewApiTest.java:45-49` 的 `@MockitoBean GoalRepository / CheckInRepository`。它们验的是"HTTP 层的字段与状态码"，类注释写得很清楚："仓储层用 mock 保证响应内容可控"。
- `spring.jpa.hibernate.ddl-auto: none`（`application.yml:14`）= 启动时不校验库表是否与实体对得上。

于是整套 347 条测试跑完，发到 MySQL 的语句只有 `schema.sql` / `data.sql` 和几条"数行数看有没有写脏"的 `count(*)`。**7 个派生查询生成的 SQL 一次都没执行过**：

| 仓储 | 方法 | 谁在用 |
| --- | --- | --- |
| `GoalRepository` | `findFirstByUserIdAndStatusOrderByCreatedAtAsc` | 全站"主目标"口径（today / stats / progress / nudge / rejoin / review / assistant 七处） |
| `GoalRepository` | `findByUserIdAndStatusOrderByArchivedAtDesc` | 目标页归档列表排序 |
| `CheckInRepository` | `findByGoalIdAndActualDateAndStatus` | 今日是否已打卡 |
| `CheckInRepository` | `findByGoalIdAndActualDate` | 打卡覆盖当天记录（**注意：不带状态过滤**） |
| `CheckInRepository` | `findByGoalIdAndActualDateBetweenAndStatus` | 完成率、热力图、趋势、提醒判定的取数 |
| `CheckInRepository` | `findFirstByGoalIdAndStatusOrderByActualDateDesc` | 断签天数从最后一次打卡算起 |
| `NudgeRepository` | `findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` | 提醒当天去重 |

这几个方法名里的每一个词都是业务口径：`Between` 含不含两端决定完成率分母差一天，`OrderByCreatedAtAsc` 取哪条决定"主目标"是谁，`AndStatus` 漏了会把跳过当完成。现在它们**只是恰好对**——由 mock 的桩替它们回答了问题。

已经有两处实测到的具体风险：

1. **提醒的"当天"窗口与数据库的时间精度对不上。** `nudge.triggered_at` 是 `DATETIME`（无小数秒），而 `NudgeService.java:122-125` 用 `[今天 00:00:00, 今天 23:59:59]` 做窗口。本机 MySQL 8.4.9 实测：`CAST('2026-12-10 23:59:59.600000' AS DATETIME)` 返回 **`2026-12-11 00:00:00`**——不是截断而是**四舍五入到次日**。也就是说跨零点前那 0.5 秒里生成的提醒（实测阈值是 `.500`），落库后跑出了"今天"的窗口。后果是当天重复推一条、用户点"知道了"又冒出来。mock 永远测不到这件事，因为桩直接返回你塞给它的那条记录。**而且这个舍入规则与列无关**：`schema.sql` 里四个 `DATETIME` 列（`goal.created_at` / `goal.archived_at` / `check_in.recorded_at` / `nudge.triggered_at`）全受同一影响，本变更只在 `triggered_at` 上把它刻画了出来（其余三列的同形风险已经 T11 审查补记到 `evidence/findings-for-followup.md`，待后续变更一并评估）。
2. **同日两行打卡记录时，取单条的查询没有兜底。** `check_in` 只有普通索引 `idx_check_in_goal_date`，**没有 `(goal_id, actual_date)` 唯一约束**（`schema.sql`），而 `CheckInService.java:34` 用的是不带状态过滤的 `findByGoalIdAndActualDate` 并期望返回一条。库里出现同一天两行时会发生什么，是**待真库验证**的——现有测试给不出答案，因为桩里只有一条。

顺带一条同样没被保护的东西：实体与列名靠隐式驼峰转换（`CheckIn.actualDate` → `actual_date`），配合 `ddl-auto: none` 的"不校验"，**改个字段名或列名不会有任何测试变红**，只会在用户那天打开页面时炸掉。

## What Changes

1. **取数检查直接跑在本机现有数据库上**（用户 2026-12-10 拍板：普通检查不连库，取数检查可以例外，**允许碰业务库**）。因此不新建测试库、不改连接串、不新增任何 Maven 依赖，只把测试侧的库表校验开关打开。
2. **给 7 个派生查询逐个写真库语义用例**，每条只断言"这个方法在真实 MySQL 上返回的是不是业务要的那批行、这个顺序"：包含 `Between` 两端是否含、`findFirst...OrderBy` 在多条时取哪条（按创建时间还是按 id）、状态过滤是否漏、跨目标与跨用户是否串味。（原拟还包含"`archived_at` 为空时排序落点"，执行时已删除：`GoalService.archive()` 总是同时设 `status` 与 `archived_at`，该形状在生产不可达，按 YAGNI 不造数——见 tasks 修订记录。）
3. **让实体↔列名的映射在测试启动时被校验**（测试侧的 JPA 校验模式），生产配置一字不动。这样列名漂移会在跑测试时立刻暴露，而不是等上线。
4. **与业务数据共存的安全边界**（允许碰库不等于可以乱碰）：造数一律用独立的 `user_id`，每条用例跑完**事务回滚**；**不删、不改、不覆盖库里已有的任何业务行**，也不依赖它们的内容（现在开发库里有 3 条目标、其中一条是 active 的「每天喝一口水」，用例必须对此无感知）；不用固定主键造数；跑前跑后对既有业务行做快照比对。
5. **每条用例必须能证伪**：写完后做一次"故意改坏"验证（改坏查询边界或参数 → 用例必须变红 → 还原）。改不红的用例等于没写，不允许进入归档。
6. **发现真实缺陷时的纪律**：如实记录现象与影响面，**本变更不改任何业务语义与表结构**。要加唯一约束、要改查询口径、要修提醒窗口，一律回到提案补范围或另立 `fix-*` 变更，经确认后再做。

**明确不做（防范围膨胀）**

- **不迁移既有的 8 个 `@SpringBootTest` 类**。它们本就连本机库，而按用户定下的口径这正是允许的姿态；本变更只负责把这个姿态的边界（回滚、不碰既有行）用测试证明干净。
- **不引入 Flyway / Liquibase / Testcontainers / H2**。前两者项目已明确决定不引入（2026-12-04 拍板）；后两者在新口径下彻底没必要——直接连本机库即可，且不新增依赖与新前置条件（`backend.md §1` 的 YAGNI 约束）。
- **不给 `check_in` 加唯一索引**，也不改 `CheckInService` 的查询。是否要加，取决于第 2 步真库用例的结果。
- **不给 DTO / 实体 getter-setter / 空的 `UserSettingsRepository` 写测试**（无自定义方法，无行为可验）。
- **不建测试基类、fixture 工厂、流式构造器**——先照写，同一份造数第三次重复时才提炼。

## Impact

**代码**

- 新增 3 个测试类：`goal/GoalRepositoryTest`、`checkin/CheckInRepositoryTest`、`nudge/NudgeRepositoryTest`（含顺带验证 `user_settings` 列映射）；T1 的数据源探针是一次性验证，不留在仓库。
- 新增 1 处测试侧配置：在测试类注解里打开库表校验模式（`spring.jpa.hibernate.ddl-auto=validate`）。**不改连接串、不新建库、不新增 `src/test/resources/` 配置文件**。
- **生产代码零改动**：`src/main` 下 Java、`application.yml`、`schema.sql`、`data.sql` 全部不动。

**specs**：在变更 `fix-backend-test-env-coupling` 新建的能力 `backend-test-hermeticity` 下增量 2 条 Requirement（① 仓储语义有真库用例且不改动既有业务数据；② 实体与库表映射在测试期受校验）。

**规则文件（已获用户定调 2026-12-10）**：`.qoder/rules/backend.md §6` 现有"测试…不依赖真实数据库"一句需要改写为分层表述：普通测试仍不依赖数据库；**取数语义测试可以连本机业务库，但必须事务回滚、不得改动既有业务行**。改动本身仍列为独立条目（T8）并在执行前把新文字给你看一眼——规则是硬层，不能静默改。

**共享契约基线**：不动。零新端点、零新字段、零口径变化——本变更**验证**既有口径，不重定义任何口径。

**前端与类型链**：零影响；以 `frontend/src/lib/api-schema.d.ts` 无 diff 反证。

**前置依赖**：依赖 `fix-backend-test-env-coupling` 先落地（统一注解与"不靠手工清环境"的回归口径由它建立）。顺序不可颠倒，否则本变更新增的测试类会继续继承环境耦合。

**破坏性**：无。测试总数只增；若真库用例暴露出缺陷，是既有缺陷显形，不在本变更内顺手改。
