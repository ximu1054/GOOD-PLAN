# 后端约定（backend）

对 `backend/` 下所有代码改动强制生效。技术栈已定，不在实现阶段重开选型讨论。

## 1. 技术栈与结构

- Spring Boot 3.5（父 POM 管理版本）+ Java 17 + Maven；Spring Web + Spring Data JPA + MySQL 8；springdoc 2.8.17（OpenAPI 3.1）。
- **禁止**引入 Spring Security、缓存、消息队列、响应式栈等当前用不到的依赖（YAGNI）。需要时先走提案。
- 按业务能力分包：`checkin` / `goal` / `nudge` / `rejoin` / `stats` / `today`；包内固定四层：`XxxController` → `XxxService` → `XxxRepository` → 实体与 `XxxRequest/Response`。
- 依赖注入一律构造器注入，字段 `private final`；**禁止** `@Autowired` 字段注入。
- Controller 只负责路由、HTTP 方法、状态码；业务规则（校验、冲突、计算）放 Service。

## 2. 单用户定位

- 用户身份固定常量 `USER_ID = "dev-user"`（各 Service 内已有写法）；不引入登录、会话、鉴权、多用户参数。
- 接口**禁止**出现 `userId` 路径参数或查询参数。

## 3. 错误与状态码

- 参数非法 → `400`；资源不存在 → `404`；业务冲突（如已有 active 目标）→ `409`，统一用 `ResponseStatusException(HttpStatus, "中文原因")` 抛出（见 `GoalService.create`）。
- 错误响应不得暴露堆栈、SQL、内部类名。
- 校验规则（空值、长度上限等）写在 Service，与 spec 的 Scenario 对应，并为每条规则配单测。

## 4. 时间与日期

- 日期语义用 `LocalDate`（打卡日、月历格），时间戳用 `LocalDateTime`（创建时间、触发时间）。
- 不引入额外时区转换层；DATETIME 沿用现有 JDBC 行为（连接串 `serverTimezone=UTC`）。
- 跨日边界按服务端时区判定，不在业务代码里手动 `+8` / `-8`。

## 5. 业务不变量

- 只允许 1 个 active 目标；创建前若已存在则抛 `409`（`shared-contract-baseline.md` D1）。
- 主目标口径固定：`findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`，不得另起第二套查询（会同时影响 today / stats / rejoin / nudge 四个单元）。
- 断签不物理删除、不清空任何打卡记录；`streak` 保留但不对外暴露。
- 完成率在查询层计算（已打卡天数 / 应打卡天数，起点为目标创建日），不存冗余字段。
- 不返回 streak / 连续天数类数据。

## 6. 测试

- JUnit 5 + Spring Boot Test；Service 单测用 Mockito mock Repository，Controller 用 MockMvc。
- 测试使用随机端口，不占用 8080。Service 与 Controller 测试不依赖真实数据库（仓储用 mock）。**唯一例外**（用户 2026-12-10 定调）：仓储语义测试允许直连本机业务库（与生产同一连接串与 `serverTimezone=UTC`），但必须在事务内造数并回滚、不得以 `UPDATE` / `DELETE` 或固定主键改动既有业务行、不得依赖既有业务行的内容；造数用独立 `user_id`，跑前跑后对既有业务行做快照比对。
- 每条业务规则与边界（空输入、超长、冲突、不存在）都要有对应用例。
- **禁止**删除、跳过或放宽断言来让测试通过。

## 7. 契约联动

- DTO 或端点改动必须在同一次变更内重新生成前端类型（`cd frontend; npm run gen:api`），并保证前端测试与构建通过。
- 具体字段、可空性、schema 命名、状态码约定见 `api-conventions`；表结构变更见 `database`。
