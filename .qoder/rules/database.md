# 数据库约定（database）

对 `backend/src/main/resources/` 下的 `schema.sql`、`data.sql` 及所有 JPA 实体映射强制生效。

## 1. 连接与环境

- MySQL 8，库名 `kuajing`；连接串默认 `jdbc:mysql://localhost:3306/kuajing?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true`。
- 连接信息只从环境变量覆盖：`DB_URL` / `DB_USERNAME` / `DB_PASSWORD`。**禁止**在代码或脚本里写死生产连接。
- `serverTimezone=UTC` 属既定配置，不得随手改动——会直接改变 DATETIME 的读写时刻。

## 2. 表结构唯一来源是 schema.sql

- `spring.jpa.hibernate.ddl-auto: none`：**禁止**依赖 JPA 自动建表、改表、删表。
- 表结构一律写进 `schema.sql`，用 `CREATE TABLE IF NOT EXISTS` 保证可重复执行。
- 当前无迁移框架（无 Flyway / Liquibase），**且已决定不引入**（2026-12-04 用户拍板：走手写 ALTER，不为表结构变更增加依赖与目录）。不要重复提议引入迁移工具。
- 因此每次给已有表加列，提案里必须列出「给已存在库执行的那条 `ALTER TABLE` 语句」，并在验证步骤写明「执行后重启、确认列已存在」；不能只改 `CREATE TABLE`——`IF NOT EXISTS` 只对不存在的表生效。
- 不留无用表、无用列；新增字段必须评估对 today / stats / rejoin / nudge 四个单元的影响。

## 3. 种子数据必须幂等

- `spring.sql.init.mode: always` → `data.sql` **每次启动都会执行**。
- 写法只允许幂等插入：固定主键 + `INSERT IGNORE`（现状：goal id=1、user_settings id=1）。
- **禁止**在 `data.sql` 里写 `UPDATE` / `DELETE` 覆盖用户数据，**禁止**塞模拟打卡历史或临时数据（启动一次就永久污染）。
- 种子态约定：dev-user 一个 active 目标、无打卡记录、干预开关默认开启。

## 4. 现有四张表（不得擅自改结构）

| 表 | 字段 |
| --- | --- |
| `goal` | id, user_id, title, description, mini_action, anchor, status, created_at, archived_at |
| `check_in` | id, goal_id, actual_date, recorded_at, is_downgraded, status |
| `nudge` | id, goal_id, type, content, triggered_at, status, rule_hit |
| `user_settings` | id, nudge_enabled |

- 表间不建外键约束（现状如此），一致性由应用层保证；不要单独给新表补 FK 造成风格不一。
- `goal.status` 取值为 `active` / `archived`；其他状态字段沿用代码中已有常量，不新增未定义取值。
- `check_in` 的 `(goal_id, actual_date)` 由唯一索引 `uk_check_in_goal_date` 约束（2026-12-10 由变更 `fix-checkin-same-day-uniqueness` 落地）：**同一目标同一天最多一条打卡记录**是数据库不变量，任何写入路径（Service、手工、脚本）都受同一保护；不得为「一天多行」留口子。该约束保证「同日两行并存时取单条查询抛异常」这个形状从源头不可达。

## 5. 索引

- 普通索引命名 `idx_<表>_<列组合>`；**唯一索引命名 `uk_<表>_<列组合>`**（2026-12-10 由变更 `fix-checkin-same-day-uniqueness` 落地）。
- 现有索引：`check_in` 的唯一索引 `uk_check_in_goal_date (goal_id, actual_date)`（由原普通索引 `idx_check_in_goal_date` 替换而来）与 `nudge` 的 `idx_nudge_goal_triggered (goal_id, triggered_at)`。
- **列组合完全相同的普通索引与唯一索引不得并存**：唯一索引在最左前缀上覆盖同样的查询用途，留着旧索引只是让每次写入多维护一棵树；替换时用一条 `ALTER TABLE … DROP INDEX …, ADD UNIQUE KEY …` 原子完成，避免出现两个同列索引并存的中间态。
- 新增查询按等值列在前、范围列在后的顺序建复合索引；不要为低频查询滥加索引。

## 6. 数据不变量（硬底线）

- **断签不清空、不物理删除任何打卡记录**；任何"重置进度"的实现都必须先回提案。
- 不存冗余的完成率、连续天数等派生字段，一律查询层计算。
- `streak` 字段可保留但不对外暴露，也不得作为展示依据。
- 归档只改 `status` 与 `archived_at`，不删行。

## 7. 日期与时区

- `actual_date` 为 DATE，按日期字面值比较，无时区语义。
- `goal.created_at` / `goal.archived_at`（可空）/ `check_in.recorded_at` / `nudge.triggered_at` 四个时间列**统一为 `DATETIME(6)`（带微秒精度）**，经 JDBC 时区转换；实测 `nudge.triggered_at` 入库为 UTC（本地 09:02 → 库 01:02）。精度于 2026-12-10 由变更 `fix-datetime-day-rollover` 统一放宽（`schema.sql` 已改，已存在的本机库已手工 `ALTER`）。
- 跨日判定在应用层按服务端时区完成，**禁止**在 SQL 里做 `+8` / `-8` 之类的手工时区加减。

### 查数据的三条硬注意事项（2026-12-10 真库实测，来源 `add-repository-layer-tests` 的 `evidence/findings-for-followup.md`）

- **绕过程序直接读库，日期归属会错一天**。库里 DATETIME 列存的是 UTC 字面值（本地 09:02 → 库 01:02），而 `actual_date` 是无时区 DATE。用数据库客户端、原生 SQL 报表或数据导出判断"这条记录算哪天"时，必须先显式换算（如 `CONVERT_TZ(recorded_at,'+00:00','+08:00')` 再取日期），**禁止**直接拿库内字面值的日期部分下结论。本条只约束排查与报表这类临时查询；应用内的业务 SQL 仍按上一条禁止手工时区加减（换算交给连接层）。
- **同一个时间列有两种读法，相差 8 小时，别以为自己读到的是同一样东西**。走对象关系映射（JPA）读回的是换算回本地的时刻；用底层通用连接（`JdbcTemplate.getObject`）读到的是库内 UTC 字面值。写取数用例时的硬规则：要断言"库内字面值"必须用底层连接；要断言"JPA 读回值"必须先 `flush()` + `clear()` 再读，否则会命中一级缓存、拿到与写入值连纳秒都相同的假读数（看似往返一致，实则根本没查库）。T1 探针首轮就踩过这个坑。
- **本项目已统一用 `DATETIME(6)`，禁止新建无小数秒的时间列**（2026-12-10 由变更 `fix-datetime-day-rollover` 落地：四个时间列已 `ALTER` 为 `DATETIME(6)`，`schema.sql` 同步）。历史背景：MySQL 8.4.9 的无小数秒 `DATETIME` 对小数秒是**四舍五入（round-half-up）而非截断**，实测阈值 `.500`——`23:59:59.499999` 不进位、`23:59:59.500000` 进位为次日 `00:00:00`，会使当天最后半秒写入的记录归属到次日（提醒当天去重失效、目标起始日后移、当天打卡被误判成补签）。新建表或给既有表加时间列时 SHALL NOT 再使用无小数秒的 `DATETIME`；若需改已有列，提案里必须列出给已存在库执行的 `ALTER TABLE ... MODIFY COLUMN`（重述 `NOT NULL` / 可空约束），并按上面两条注意事项实测日界。
