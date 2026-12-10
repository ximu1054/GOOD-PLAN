# AGENTS.md

面向 AI 协作者与新成员的项目入口文档。

## 项目概览

「归队」AI 目标打卡助手（项目代号：Good Plan，仓库 Q-step1），前后端分离架构。核心理念是"反放弃引擎"：断签前干预、断签后无损归队。首页 MVP 已交付并全部归档（今日面板与打卡、补签·如实留痕、进度摘要、低干预提醒、断签归队、目标管理、进度页、首屏信息层次重排、周度归因小结卡、助手对话、案例接地计划流程、计划意图主动询问、品牌栏天气、经验搜索接地）；后续改动仍走 `openspec/changes/` 提案流程。产品方案（调研验证 + 产品大纲 + MVP Spec）见 [docs/归队-AI目标打卡助手-产品方案.md](docs/归队-AI目标打卡助手-产品方案.md)。

## 技术栈结论（已定）

- **前端**：React 18 + TypeScript 5 + Vite（`frontend/`，开发端口 5173）
- **UI 组件库**：shadcn/ui + Tailwind CSS（已接入）
- **后端**：Spring Boot 3（Java 17）+ Maven（`backend/`，端口 8080）；助手回复生成用 Spring AI Alibaba（百炼 / 通义千问 `qwen-plus` + `text-embedding-v3`）做 RAG 接地，带 A1–A6 模板兜底降级
- **数据库**：MySQL 8（本地库 `kuajing`，连接配置支持环境变量覆盖）

**决策理由见 [docs/adr/0001-技术栈选型.md](docs/adr/0001-技术栈选型.md)、[docs/adr/0002-项目定位转向归队打卡助手.md](docs/adr/0002-项目定位转向归队打卡助手.md)、[docs/adr/0003-前端UI组件库选型.md](docs/adr/0003-前端UI组件库选型.md)、[docs/adr/0004-引入Spring-AI与RAG知识库.md](docs/adr/0004-引入Spring-AI与RAG知识库.md)。** 技术栈已固定，不要在后续任务中重开选型讨论。

## 目录地图

| 路径 | 职责 |
| --- | --- |
| `.qoder/rules/` | 始终生效的硬规则共 7 份：spec-driven-workflow（提案流程）、coding-conventions（YAGNI/DRY/TDD）、frontend-conventions、styling-conventions、backend、database、api-conventions |
| `.qoder/commands/opsx/` | 斜杠命令：explore（调研）、propose（提案）、apply（实现）、archive（归档） |
| `.qoder/skills/` | brainstorming、test-driven-development 两个可执行 skill |
| `.qoder/agents/` | 角色矩阵共 7 个：product（产品）/ interaction（交互）/ frontend（前端）/ backend（后端）/ test（测试）/ experience（体验）/ code-reviewer（审查，归档前把关）；每个角色含职责、输出格式、限制、skills、Rules、工具授权、输出语言 |
| `openspec/project.md` | 项目级规格：定位、技术栈、边界、约定 |
| `openspec/shared-contract-baseline.md` | 共享契约基线（目标/统计类提案的前置约束，上位法） |
| `openspec/parallel-dev-contract.md` | 前后端并行开发契约：worktree 物理隔离后的协作层（命名冻结、契约快照、Mock、合流验收）；以 baseline 为上位法 |
| `openspec/specs/` | 已固化能力规格（Requirement + WHEN/THEN Scenario） |
| `openspec/changes/` | 进行中的变更三件套（proposal / design / tasks） |
| `openspec/changes/archive/` | 已完成变更的只读归档（规则见其 README） |
| `frontend/` | React SPA，`/api` 开发代理指向后端 :8080 |
| `backend/` | Spring Boot REST API（`GET /api/health` + 今日 / 进度 / 目标 / 提醒 / 归队 / 复盘 / 助手 / 天气 八组业务接口，其中助手为流式推送、回复由 RAG 接地生成并带 A1–A6 模板兜底，提问先经计划意图识别、命中则主动询问是否做计划，未命中再经经验意图判定、命中则由博查搜索网友经验帖并经模型浓缩成合规短段（缺钥匙 / 搜索空则退内置经验书架，不声称搜过网）；计划草案 / 提案为案例接地只读端点，两段确认后前端复用目标接口执行；天气为高德代理只读端点）；各接口字段契约以 `openspec/specs/` 对应能力规格为准 |
| `docs/adr/` | 架构决策记录，按序号递增 |
| `docs/归队-AI目标打卡助手-产品方案.md` | 产品方案唯一来源：调研验证报告 + 产品大纲 + MVP 开发 Spec |

## 开发流程（必须遵守）

1. 任何功能改动先在 `openspec/changes/` 建变更目录，写完 proposal.md / design.md / tasks.md 并经确认后才写代码（见 `.qoder/rules/spec-driven-workflow.md`）。
2. 实现按 tasks.md 逐条推进，每条走 TDD：RED → GREEN → REFACTOR（见 `.qoder/rules/coding-conventions.md`）。
3. 完成后归档变更并同步 `openspec/specs/`。

## 模块依赖检查（必须遵守）

1. 开发任何模块，动手前先检查它依赖了哪些模块（数据来源、复用的接口/组件/类型）。
2. 如果存在依赖，先读被依赖模块在 `openspec/specs/` 里约定的数据格式，严格照做，不准另定；发现约定不满足需求时，回到提案修订被依赖模块的 spec 并经确认，而不是绕过约定自定格式。

## 前后端类型对齐（必须遵守）

- 前后端的数据类型必须自动对齐：前端 API 类型要自动从后端生成，**禁止前端自己猜测/手写后端字段**。
- 改了后端接口或 DTO，必须在同一次变更里连带更新前端类型（重新生成并通过前端测试与构建），不允许只改后端。
- 类型生成工具链已就位：后端 springdoc 暴露 `GET /v3/api-docs`（OpenAPI 3.1）；前端 `cd frontend && npm run gen:api`（需后端在线）生成 `src/lib/api-schema.d.ts`（生成物提交进仓库，日常 test/build 不依赖后端在线）；业务代码以 `components['schemas'][*]` 别名引用。
- 可空字段契约：record 组件加 `@Schema(nullable = true, requiredMode = REQUIRED)`；可空对象字段（$ref）由 `OpenApiNullabilityConfig` 规范化为 anyOf 包裹（springdoc 2.8.x 混合形态会被 codegen 忽略，见该变更 design.md 实证记录）。

## 本地运行

- 前端：`cd frontend && npm install && npm run dev`（http://localhost:5173）
- 后端：`cd backend && mvn spring-boot:run`（http://localhost:8080/api/health）
- 数据库：本地 MySQL 8，建库 `kuajing`；或用环境变量 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 指向其他实例。健康检查端点不依赖数据库。
- 取数语义测试（仓储层）：**直连本机 `kuajing` 业务库**（用户 2026-12-10 定调：普通测试不连库，取数测试可例外），与生产同一连接串与 `serverTimezone=UTC`，不另建测试库、不引入内嵌库与容器。硬边界：造数一律用 `user_id = "repo-test-user"`、类级 `@Transactional` 回滚、只 INSERT 自己造的行、**禁止 `UPDATE` / `DELETE` 既有业务行、禁止写死主键**，跑前跑后对既有业务行做快照比对（见 `.qoder/rules/backend.md §6`）。这类测试同时在测试侧开 `spring.jpa.hibernate.ddl-auto=validate`，使实体与列名漂移在跑测试时就暴露（生产仍为 `none`）。
- 后端自动化测试（364 条）：`cd backend && mvn test`，需本地 MySQL 在跑（12 个全上下文类会加载真实数据源，共起 7 个上下文）。**跑前无需准备任何环境变量**，测试结果只由代码决定：12 个全上下文类中，**9 个无钥匙类用 `@NoVendorKeysSpringBootTest`** 统一把 `DASHSCOPE_API_KEY` / `BOCHA_API_KEY` / `AMAP_API_KEY` 钉为空值（外加一行给 DashScope starter 的占位钥匙，否则上下文起不来）——其中 6 个是业务端点类（`ApiDocsTest`、`AssistantApiTest`、`PlanDraftApiTest`、`PlanIntentOfferApiTest`、`PlanProposalApiTest`、`ReviewApiTest`），3 个是取数类（`GoalRepositoryTest`、`CheckInRepositoryTest`、`NudgeRepositoryTest`，额外叠 `@TestPropertySource` 开 `ddl-auto=validate`，三者共享同一上下文）；**另 3 个类故意保持各自内联、不得换成统一注解**：`WeatherApiTest` 只钉 `amap.weather.key=`，`PlanIntentOfferRagApiTest` 与 `PlanRagDegradationApiTest` 钉的是**非空**假钥匙（它们验的就是有钥匙分支，钉空会把用例改错方向）。`assistant/rag/RagConfigTest` 用 `ApplicationContextRunner`，不加载 `application.yml`，故只钉有绑定点的 `DASHSCOPE_API_KEY=`。2026-12-10 实测（`fix-datetime-day-rollover` T8）：子进程清钥匙与设**格式合法的占位假钥匙**各跑一次，均 `Tests run: 364, Failures: 0, Errors: 0` 且 42 个测试类的分项计数逐类一致、共起 7 个上下文（日志首行带 `PROBE` 环境探针；证据见 `openspec/changes/fix-datetime-day-rollover/evidence/`（归档后移入 `openspec/changes/archive/2026-12-10-fix-datetime-day-rollover/`）；此前 `fix-backend-test-env-coupling` 的带真钥匙实测见 `openspec/changes/archive/2026-12-10-fix-backend-test-env-coupling/`）。真机冒烟需要真钥匙时另行设置，不影响自动化测试结论；**禁止**把"跑前先清环境变量"当作通过条件。
- 助手 RAG（可选）：设环境变量 `DASHSCOPE_API_KEY`（百炼密钥）后助手回复走 RAG 接地、计划流程走案例接地；**不设则自动退回 A1–A6 模板（回复）与内置简版计划 / 确定性映射（计划）**，其余功能与测试不受影响（自动化测试恒无密钥、离线、零 token）。向量文件（事实库 + 独立案例库）落 `backend/data/`（已 gitignore）。密钥只从环境变量来，绝不入库 / 入 git。
- 品牌栏天气（可选）：设环境变量 `AMAP_API_KEY`（高德开放平台 Web 服务钥匙）后天气段可查真实天气；**不设则天气端点 503 零出网、前端下拉框静默重现**，其余功能与测试不受影响（自动化测试恒离线桩上游）。钥匙只从环境变量来，绝不入库 / 入 git。
- 经验搜索接地（可选，双钥匙）：问「别人复盘都怎么做」这类话时，助手会去博查搜网友经验帖再浓缩成一小段（≤200 字、3–4 句）；需同时设 `BOCHA_API_KEY`（博查 Web Search）与 `DASHSCOPE_API_KEY`（模型浓缩）。**缺任一钥匙 / 搜索空结果 / 异常 / 浓缩文本未过护栏 → 自动退内置经验书架三条固定文案**（不声称搜过网），其余功能与测试不受影响（自动化测试恒离线桩博查 + mock 模型，零出网零配额）。博查注册送 1000 次（3 个月），超额 0.036 元/次。钥匙只从环境变量来，绝不入库 / 入 git；日志除 `sk-` 外还对 `Bearer <token>` 打码。