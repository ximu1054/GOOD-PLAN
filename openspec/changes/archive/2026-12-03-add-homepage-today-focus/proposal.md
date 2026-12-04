# Proposal: add-homepage-today-focus

## Why

首页 8 单元的第 2 个：今日焦点区是首页的核心信息区（一句话问句 + 主目标名称 + 锚点提示 + 今日完成态），当前今日面板仍是占位文案"今日功能即将上线"。

用户已撤销此前的方案 C（纯前端 mock）实现，改为**方案 A：最小后端 + 焦点区展示**——建 goal/check_in 两表 + 一个查询端点（返回主目标与今日状态），种子数据用 SQL 脚本插入；前端焦点区 TDD 实现。打卡写入留给第 3 单元。8 单元拆分保持不变，每单元仍可独立交付。

## What Changes

- **后端（backend/）**：
  - 按产品方案数据模型建 `goal` / `check_in` 两表（`schema.sql`），种子数据脚本（`data.sql`）幂等插入：dev-user 的一个进行中目标（每天背单词 / 锚点：吃完早饭），无打卡记录（今日未完成）。
  - 新端点 `GET /api/home/today`：返回主目标与今日状态，响应契约：
    - `goal`：`{ title, anchor }` 或 `null`（无进行中目标）；
    - `today`：`{ checkedIn, downgraded }`。
  - 顺带修正 pom.xml 旧定位 description 文案（此前约定的遗留项，本变更触碰后端）。
- **前端（frontend/src/）**：
  - `todayApi.ts`：fetch 真实端点（开发代理 `/api` → :8080），按契约解析。
  - `TodayFocus` 组件：问句「今天完成了吗？」+ 目标名 + 锚点提示（为空不展示）+ 三种完成态 + 无目标引导（「去定个目标」跳目标 tab）+ 加载失败文案。
  - App 今日面板接线，替换占位文案。
- **规格落盘**：新能力 spec 随本变更写入 `specs/homepage-today-focus/spec.md`（变更目录内），数据源为真实 API。

## Impact

- 影响代码：`backend/`（实体/仓库/服务/控制器 + SQL 脚本 + 配置 + 测试）、`frontend/src/`（todayApi / TodayFocus / App 及测试）。
- 环境依赖：本地 MySQL 8（库 `kuajing`，3306 已确认可达）；连接配置沿用 application.yml 现有环境变量覆盖机制。
- 影响 specs：新增能力 `homepage-today-focus`（含后端查询行为，归档时合入）；`http-server`、`homepage-shell` 不变。
- 破坏性变更：无；今日面板占位文案被替换。
- 明确不做（YAGNI）：打卡写入端点（第 3 单元）、目标 CRUD（goals-tab 单元）、Nudge 表（第 5/6 单元）、错误重试按钮、多目标切换 UI、契约不含本期 UI 不消费的字段（如 goal id，待打卡单元按需扩展）。