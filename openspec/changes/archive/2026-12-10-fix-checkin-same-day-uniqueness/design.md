# Design: fix-checkin-same-day-uniqueness

## 1. 目标与非目标

**目标**：把"同一个目标同一天最多一条打卡记录"从代码假设升级为数据库不变量，并保证违反它时**不可能**再让打卡接口进入不可自愈的报错状态。

**非目标**：不改补签判定、不改任何接口契约、不清理/删除既有打卡行、不为打卡引入锁或事务隔离调整、不在实体上声明约束（`ddl-auto: none` 下无人使用）。

## 2. 为什么修在数据层

| 候选 | 做法 | 判定 |
| --- | --- | --- |
| 只把查询改成"取一条"（`findFirstBy...` 或返回 `List` 后自取） | 零 DDL | **否决（治标）**：脏数据仍在，"这一天到底算打过几次"变成读取顺序决定的；完成率与热力图按 `Set<LocalDate>` 去重虽然侥幸不受影响，但"同日重复打卡覆盖该日记录"这个口径仍然没有实现，只是没炸 |
| 给 `checkIn()` 加 `@Transactional` + 悲观锁 / 串行化 | 复杂 | **否决（超出需求）**：单用户本机应用，用唯一索引就能得到所需的原子性；引入锁机制属 YAGNI |
| **唯一索引 `uk_check_in_goal_date (goal_id, actual_date)`** | 1 条 `ALTER TABLE` | **采纳**：不变量落在数据结构上，任何写入路径（Service、手工、脚本）都受同一保护，不依赖谁的记性 |

关键前提（已实测核对）：`src/main` 全仓从未写入 `skipped`（grep 0 命中），生产产生的 `check_in.status` 恒为 `done`；`checkIn()` 走"查到就覆盖同一行"，`backfill()` 只补**过去且晚于创建日**的那天。也就是说**代码本来就按"一天一行"在写**，唯一约束只是把这件事写进库里，不会拒绝任何现有合法行为。

## 3. 表结构变更（`database.md §2` 强制列出）

### 3.1 `schema.sql`（新库来源）

```sql
CREATE TABLE IF NOT EXISTS check_in (
    ...
    status VARCHAR(16) NOT NULL,
    UNIQUE KEY uk_check_in_goal_date (goal_id, actual_date)
);
```

（原 `INDEX idx_check_in_goal_date (goal_id, actual_date)` 该行替换掉，不保留重复索引。）

### 3.2 执行顺序与语句（给已存在的本机 `kuajing` 库手工执行）

**第一步：先查重（必须 0 行才允许继续）**

```sql
SELECT goal_id, actual_date, COUNT(*) AS rows_dup
FROM check_in
GROUP BY goal_id, actual_date
HAVING COUNT(*) > 1;
```

当前实测 `check_in` 为 0 行，预期返回空。**若非空：停手回报**，把重复清单交给用户定夺；本变更**不得**自动"保留最新一条"或删行（`database.md §6` 禁止物理删除打卡记录）。

**第二步：加约束（一条语句原子完成，避免出现"两个同列索引并存"的中间态）**

```sql
ALTER TABLE check_in
    DROP INDEX idx_check_in_goal_date,
    ADD UNIQUE KEY uk_check_in_goal_date (goal_id, actual_date);
```

**第三步：验证**

```sql
SET SESSION information_schema_stats_expiry = 0;
SELECT INDEX_NAME, COLUMN_NAME, SEQ_IN_INDEX, NON_UNIQUE
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = 'kuajing' AND TABLE_NAME = 'check_in'
ORDER BY INDEX_NAME, SEQ_IN_INDEX;
```

期望：只有 `PRIMARY` 与 `uk_check_in_goal_date`（`NON_UNIQUE = 0`），`idx_check_in_goal_date` 已不存在。

### 3.3 为什么顺手删掉旧的普通索引

两者列组合完全相同，唯一索引在最左前缀上覆盖同样的查询用途；留着旧索引只是让每次写入多维护一棵树，属"形似而非必要"的重复（`coding-conventions.md` DRY 精神在库表层的对应）。

## 4. Service 幂等兜底（**拍板项**）

加约束后并发重复打卡的物理结果：两个请求都查到 empty → 都执行 INSERT → 后提交的那个拿到数据库唯一冲突异常。若不处理，`POST` 打卡接口对那一次请求返回错误（数据是对的，再点一次就正常）。

| 方案 | 行为 | 建议 |
| --- | --- | --- |
| ① 只加约束 | 并发时失败方看到一次报错，重试点即成功；库里始终一行 | 最小改动，零业务代码变更 |
| ② 约束 + `checkIn()` 冲突后重取覆盖 | 并发时两个请求都返回成功，库里一行（后到的那次覆盖 `is_downgraded` / `recorded_at`） | **推荐**：与 `homepage-checkin-action`「同日重复打卡覆盖该日记录，不重复计次」的既有口径一致；"点了打卡却报错"对"反放弃引擎"定位是硬伤。改动约 5 行，只动 `checkIn()` |

方案② 的形状（实现时按 TDD 写，先有失败的 `CheckInServiceTest`）：

```java
try {
    checkInRepository.save(record);
} catch (DataIntegrityViolationException raced) {
    // 同一目标同一天已被并发请求写入：按既有口径改为覆盖那一行
    CheckIn existing = checkInRepository.findByGoalIdAndActualDate(goal.getId(), LocalDate.now())
            .orElseThrow(() -> raced);
    // 复制同样的字段赋值后 save(existing)
}
```

要点：`orElseThrow(() -> raced)` 保证极端情况（行又消失）下仍抛原异常而不是给出误导性错误；不新增方法、不新增字段、不改 `backfill()`。

**若用户选 ①**：本变更 §4 整体不做，T4/T5 两条任务随之删除，规格里不写"幂等"那条 Scenario，并在 tasks 修订记录里注明。

## 5. 测试可行性细节（变更二已建立的家规，本变更必须沿用）

- 取数用例仍用 `@NoVendorKeysSpringBootTest` + `@TestPropertySource(DDL_VALIDATE)` + 类级 `@Transactional`，造数只用 `repo-test-user` 前缀，不用固定主键、不写 `UPDATE` / `DELETE`。
- **唯一冲突会把测试事务标记为 rollback-only**：所以断言必须写成 `assertThatThrownBy(() -> checkInRepository.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class)`，且**必须 `saveAndFlush`**（`save()` 不 flush 就撞不到约束，用例会假绿）。冲突之后该用例内不再做需要写库的断言；只读校验用 `JdbcTemplate` 数行数（首行已 flush 可见）。
- 用例结尾断言"该 `goal_id + actual_date` 在库里只有 1 行"，把不变量本身也验一次。
- 证伪（改坏必须红）：① 把 `saveAndFlush(second)` 的 `actualDate` 改成"次日" → 必须不再抛异常（证明异常来自约束而非别的错）；② 方案② 的服务用例把 mock 的 `save` 首次抛异常改成不抛 → 必须红。
- **`validate` 抓不到唯一约束**（变更二 design §6 已实证：只核对表存在/列存在/基本类型兼容）——所以这条不变量**只有真库用例能证明**，这正是本变更必须在真库上跑的理由。
- 全量回归双环境（带真钥匙 / 子进程清钥匙 + PROBE 首行）；前端全量 + 构建；`gen:api` 无 diff；跑前跑后业务行快照比对（`check_in` 预期恒为 0 行）。

## 6. 规格增量（归档时合入，原文照此）

- `homepage-checkin-action` / Requirement「同日重复覆盖」新增：
  - **Scenario: 并发重复打卡不产生第二行** — WHEN 两个打卡请求针对同一天几乎同时到达 THEN 数据库中该目标该天最多一条 `check_in` 记录 AND 第二次写入 SHALL 被数据层唯一约束拒绝而不是静默新增行
  - **Scenario: 重复提交对调用方表现为幂等**（仅采纳方案② 时写入）— WHEN 打卡写入撞上同日唯一约束冲突 THEN 接口仍返回正常打卡视图 AND 该天的记录被本次请求的降级标记与记录时间覆盖
- `backend-repository-semantics` / Requirement「数据访问语义有真库用例保护」新增：
  - **Scenario: 同日单行由唯一约束保证且只能由真库用例证明** — WHEN 用例尝试为同一 `goal_id + actual_date` 写入第二行 THEN 数据库必须以唯一约束冲突拒绝 AND 该断言 SHALL 在真库上执行（测试期的库表映射校验不校验索引与唯一约束，无法替代）

## 7. 残余风险与交互

- **`backfill()` 与约束的交互**：它的守卫只检查"该天是否已有 `done` 行"。因为生产写入的 `status` 恒为 `done`，守卫与唯一约束等价，不会拒绝任何合法补签。**若**将来引入非 `done` 状态的同日记录（当前 spec 无此需求），补签会由"插入第二行"变为"抛数据库冲突"——那时需要回到提案把守卫改成按 `(goal_id, actual_date)` 判存在，而不是现在就预防。
- **并发补签的行为变化**：加约束前，两个补签请求并发会写出同日两行（之后打卡主路径永久坏掉）；加约束后失败方拿到一次数据库冲突 500，重试即得 409「这天已经打过卡了」。**这是改善不是回归**，但属本变更引入的行为变化，如实留痕；按 YAGNI 不为它加兜底（补签是单用户低频操作，且冲突后重试即可成功）。
- **单用户前提下不改变任何展示口径**：完成率与热力图的按日去重（`StatsService.java:52-60` 用 `Set<LocalDate>`）行为不变。
- **索引替换后 `check_in` 的写放大略降**（少一棵二级索引树），对本机单用户规模无感。

## 8. 回滚

```sql
ALTER TABLE check_in
    DROP INDEX uk_check_in_goal_date,
    ADD INDEX idx_check_in_goal_date (goal_id, actual_date);
```

回滚需同时回退 `schema.sql` 的索引行，以及（若采纳方案②）`CheckInService.checkIn()` 的冲突兜底与对应两条用例。回滚会把不变量退回"仅代码假设"状态，须如实记入规格。

## 9. 待用户拍板的点

1. 是否采纳 design §4 的**方案②**（并发重复打卡对用户表现为幂等成功），还是只做**方案①**（加约束，冲突那次仍报错）。我推荐 ②。
2. §3.2 的查重 SELECT 与 `ALTER TABLE` 将**在本机 `kuajing` 业务库上手工执行**（当前 `check_in` 0 行），是否授权。
3. 索引替换（删旧普通索引、建唯一索引）而不是"两个索引并存"，是否认可。
4. 本变更排在 `fix-datetime-day-rollover` 之后串行执行，是否认可。
