# Design: add-homepage-today-focus

## 方案概述

方案 A：最小后端 + 焦点区展示。后端建两表 + 一个只读查询端点（种子数据 SQL 插入），前端焦点区消费真实 API。打卡写入、目标 CRUD 均不做（后续单元）。

## 后端

### 表结构（按产品方案数据模型，报告为唯一来源）

`src/main/resources/schema.sql`（`CREATE TABLE IF NOT EXISTS`，可重复执行）：

- `goal`：id bigint PK AUTO_INCREMENT / user_id varchar / title varchar / description text / mini_action varchar / anchor varchar NULL / status varchar（active|archived）/ created_at datetime / archived_at datetime NULL
- `check_in`：id bigint PK AUTO_INCREMENT / goal_id bigint / actual_date date / recorded_at datetime / is_downgraded boolean / status varchar（done|skipped）；索引 (goal_id, actual_date)

`data.sql`（幂等种子）：`INSERT IGNORE` 固定 id=1 的 dev-user 目标（title 每天背单词、mini_action 背 5 个单词、anchor 吃完早饭、status active）；不插打卡记录 → 今日未完成。

配置：application.yml 增加 `spring.sql.init.mode: always`（ddl-auto 已为 none，不动）。JPA 实体按表全字段映射（表结构来自报告数据模型，非预留设计）；查询只消费本期字段。

### 端点与查询口径

`GET /api/home/today` → `TodayController` → `TodayService`：

- **主目标**：`user_id='dev-user'` 且 `status='active'` 的目标中 `created_at` 最早的一个（MVP 单主目标口径，报告未定义选取规则，此处为本变更的设计决定）；无则 `goal: null`。
- **今日状态**：主目标当日（服务器本地日期 `LocalDate.now()`）`status='done'` 的 check_in 记录存在 → `checkedIn: true`；`downgraded` 取该记录 `is_downgraded`；无目标或无记录 → 均 false。
- 响应 DTO 只含契约字段：`{ goal: { title, anchor } | null, today: { checkedIn, downgraded } }`，不暴露实体。

### 文件结构

```
backend/src/main/java/com/kuajing/backend/
  goal/Goal.java  GoalRepository.java
  checkin/CheckIn.java  CheckInRepository.java
  today/TodayController.java  TodayService.java  TodayResponse.java
backend/src/main/resources/
  schema.sql  data.sql  application.yml（增 sql.init）
```

### 后端测试策略

沿用现有 @WebMvcTest 风格，不引入 H2/Testcontainers：

- `TodayServiceTest`：Mockito mock 两个 Repository，覆盖主目标选取（多个 active 取最早 / 无 active）、今日三态（无记录 / done / done+降级）、skipped 不计入。
- `TodayControllerTest`：@WebMvcTest + @MockitoBean TodayService，断言 200 与 JSON 结构（有目标 / goal null）。
- 真实 MySQL 上的建表、种子、查询正确性由运行验证任务用 curl 证明（RED→GREEN 单测不依赖数据库）。

## 前端

```
frontend/src/
  lib/todayApi.ts               # getToday(): fetch('/api/home/today')，非 2xx 抛错
  lib/todayApi.test.ts          # stub fetch：URL 正确 / 解析响应 / 非 2xx 抛错
  components/TodayFocus.tsx     # 自行取数（useEffect + useState），props: { onGoToGoals }
  components/TodayFocus.test.tsx
  App.tsx                       # 今日面板渲染 <TodayFocus onGoToGoals={() => setTab('goals')} />
  App.test.tsx                  # 今日面板断言更新 + 无目标跳转集成用例
```

- 完成态文案：未完成「今天还没完成」；已完成「今日已完成」；降级「今日已完成 · 最小动作」。不出现 streak。
- 锚点提示「锚点：{anchor}」，为空不展示。
- 加载中「加载中…」；**请求失败展示「加载失败，请稍后重试」**（真实 API 会失败，此为本期必需行为，非预留），无重试按钮。
- 无目标：引导文案 + 「去定个目标」按钮（复用 shadcn Button），点击跳目标 tab。
- 不含打卡按钮（第 3 单元）。
- 组件测试用 `vi.mock('@/lib/todayApi')` 提供数据变体（含 reject 变体测失败态）；不引入状态管理库、不新增 UI 组件。

## 取舍

- **建表方式**：schema.sql + data.sql（用户指定 SQL 脚本种子）vs ddl-auto=update（不可控、无种子脚本）——选前者。
- **后端测试**：Mockito 单测 + 运行验证 vs @DataJpaTest+H2（新增依赖、MySQL 方言差异风险）——选前者，与现有测试风格一致。
- **组件内取数 vs App 取数下发**：组件自治，App 保持壳职责；第 3 单元需要共享今日状态时再提升（届时是真实需求）。
- **失败态**：真实 API 必须定义失败行为，最小文案兜底；重试/错误边界等不做（YAGNI）。