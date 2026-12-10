# Proposal: fix-checkin-same-day-uniqueness

> 范围来源：变更 `add-repository-layer-tests` 真库用例实测出的 `evidence/findings-for-followup.md` 缺陷 2（中）。这是用户 2026-12-10「三个小毛病要修」里的第三个；前两个（提醒关不掉、当天打卡被算成补签／起始日后移）在 `fix-datetime-day-rollover`。

## Why

打卡表 `check_in` 对"同一个目标同一天最多一条记录"这件事**只在代码里假设，数据库里没有任何保证**。

- `schema.sql:14-22` 给 `(goal_id, actual_date)` 建的是**普通索引** `idx_check_in_goal_date`，不是唯一索引 —— 库里允许同一天并存任意多行。
- `CheckInService.java:34` 取当天记录用的是 `findByGoalIdAndActualDate(goalId, LocalDate.now())`，**不带状态过滤**，返回类型是 `Optional<CheckIn>`。Spring Data 对返回 `Optional` 的查询**命中多行时直接抛异常**，不是取第一条、也不是返回空。

真库用例已经把这个形状造出来并跑过（`evidence/t2-t4-first-run.log` 的 `OBS-T3-6` 段）：

```
同日两行（skipped id=9015, done id=9016）
→ findByGoalIdAndActualDate THREW IncorrectResultSizeDataAccessException:
  Query did not return a unique result: 2 results were returned
```

后果落在**打卡这条主路径**上：一旦库里存在同日两行，用户点打卡就报错，而且**再点还是报错、无法自愈**（`CheckInService.java:53-55` 不许补今天、`:59-61` 不许覆盖已有 done 行，没有任何入口能清掉多出来的那行）。

这事不是纯理论。`CheckInService.checkIn()` **没有事务包裹**（类上无 `@Transactional`，方法内是"先查 → 再存"两步）：两个打卡请求在极短时间内到达（双击、网络卡顿后重试、前端重复提交）会各自都查到"今天还没有记录"，然后各插一行 —— 从此这个目标当天的打卡就坏了。此外任何手工修数据、脚本补数都会踩到同一个形状。

顺带说清一件事：**这次是本盘查以来成本最低的时机**——实测 `check_in` 当前为 **0 行**，没有历史重复数据要清理。拖到用户真打了几十天卡之后再加约束，就要面对"先查重、再决定保留哪条、要不要删行"的脏活，而删行与 `database.md §6`「不物理删除任何打卡记录」直接冲突。

## What Changes

1. **给打卡表加"一天只能一条"的数据库规矩**：`schema.sql` 里把 `check_in` 的普通索引 `idx_check_in_goal_date (goal_id, actual_date)` 替换为唯一索引 `uk_check_in_goal_date (goal_id, actual_date)`。同一列组合只留一个索引（唯一索引本身就能服务查询），不叠加冗余索引。已存在的库要**手工执行 `ALTER TABLE`**（design §3 给出原文，含执行前的查重语句）。
2. **让并发重复打卡变成幂等，而不是把异常甩给用户**（**这一条是可选拍板项，见 design §4**）：`CheckInService.checkIn()` 捕获唯一约束冲突后重新取该行、按同样规则覆盖更新，返回正常结果。理由：加了唯一约束后，两个并发请求的失败方会拿到一次数据库冲突错误；不加这层兜底，"点了一下打卡却报错"仍然是用户可见的坏体验，而且"同日重复打卡覆盖该日记录，不重复计次"本来就是 `homepage-checkin-action` 写过的口径。
3. **两条真库/单测用例先行（必须先红）**：① 同一个 `goal_id + actual_date` 插第二行必须被数据库拒绝；② 打卡遇到唯一约束冲突时必须自愈并返回视图，不再抛出错误。
4. **改写那条只是"记录现状"的观测用例**：`CheckInRepositoryTest.observation6` 现在只把"抛异常"打进日志留档。加约束后那个形状**在库里造不出来了**，用例必须改为"断言数据库拒绝第二行 + 取单条查询稳定返回唯一行"。
5. **查询本身不加状态过滤、不改返回类型**：有了数据层唯一约束，`findByGoalIdAndActualDate` 返回 `Optional` 就是正确的，不需要改成 `List` 再自己挑。

**明确不做（防范围膨胀）**

- **不删、不改任何既有打卡行**（当前 0 行，本条自然满足）；若查重发现历史重复行，**停手回报由用户定夺**，不得自动"保留最新一条"。
- **不改补签口径、不动 `recorded_at` 判定逻辑**：属 `fix-datetime-day-rollover`。
- **不给实体加 `@Table(uniqueConstraints=...)`**：项目 `ddl-auto: none` 禁用自动建表，该声明只服务于"让 Hibernate 建表"，加了就是无人使用的装饰；而且 `validate` 本来也不校验约束（变更二 design §6 已实证）。
- **不改 `findByGoalIdAndActualDateAndStatus`**（补签守卫用）与其余三个查询方法。
- **不引入分布式锁、不给打卡接口加 `@Transactional` + 隔离级别调整**：唯一约束已经提供所需的原子性保证，加锁是超出需求的预留。
- **不做"跳过(skipped)"状态相关的任何设计**：全仓 `src/main` 里从未出现 `skipped`（实测 grep 0 命中），生产写入的 `status` 恒为 `done`，不存在"同一天既要记跳过又要记完成"的真实需求。

## Impact

**代码**

- `backend/src/main/resources/schema.sql`：`check_in` 表定义里索引行替换为唯一索引。
- `backend/src/main/java/.../checkin/CheckInService.java`：**仅在采纳 design §4 方案② 时改动**（`checkIn()` 内约 5 行冲突兜底），`backfill()` 不动。
- 测试：`CheckInRepositoryTest`（observation6 改写 + 新增唯一约束用例）、`CheckInServiceTest`（方案② 的幂等用例）、可能涉及 `CheckInApiTest` 的 500/200 期望。
- **不改**：任何 DTO / 端点路径 / 响应字段 / 状态码约定 / 前端代码。

**已存在的库**：需先跑一条查重 SELECT（预期 0 行），再手工执行 1 条 `ALTER TABLE`；不引入迁移工具。

**specs 增量**（随本变更归档时合入）

- `homepage-checkin-action` / Requirement「同日重复覆盖」新增 Scenario「并发重复打卡不产生第二行」与「重复提交对调用方表现为幂等」（后者仅在采纳方案② 时写入）。
- `backend-repository-semantics` 新增 Scenario「同日单行由唯一约束保证，且只能由真库用例证明」（映射校验抓不到约束，变更二已实证）。
- 规则文件：`.qoder/rules/database.md §5` 补一句唯一索引命名约定（`uk_<表>_<列组合>`），§4 表结构说明同步。

**共享契约基线**：不动（零新端点、零新字段、统计口径不变；"同日去重"口径本就是基线既有约定）。

**前端与类型链**：零影响，`api-schema.d.ts` 应无 diff。

**破坏性**：对**新写入**形状有约束力（同日第二行会被拒），对既有数据无影响（0 行）。若采纳方案②，打卡接口在并发冲突时的表现由"报错"变为"幂等成功"——这是**用户可见行为的改善**，需用户点头。

**前置依赖**：建议排在 `fix-datetime-day-rollover` **之后**串行执行（两者都要改 `schema.sql` 与 `CheckInRepositoryTest.java`，同时开工必冲突）；同样以变更二归档为规格前置。
