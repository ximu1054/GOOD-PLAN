# Design: add-assistant-rag-knowledge-base

## 方案总述

在既有 `assistant` 包旁新增 `assistant/rag` 子包，用 Spring AI Alibaba 接入阿里云百炼（通义千问）。**替换点严格限定在 `AssistantService.compose` 内部**——这正是 `ai-planning-chat` 规格预留的「生成回复的内部实现」：

1. **灌注**：把用户真实数据（目标含归档、近况打卡事实、当前进度、最新周度小结、归队状态）**经既有只读服务**整理成少量「事实文档」，用 `text-embedding-v3` 转向量存入 `SimpleVectorStore`（本地文件持久化）。用「数据指纹」增量刷新，省 token。
2. **检索 + 生成**：本轮提问做 topK 相似度检索 → 把检索到的事实 + 裁剪后的历史 + 提问组装进 prompt → `qwen-plus` 生成回答（`.call()` 取全文）。
3. **护栏 + 降级**：生成文本过「禁词 / streak 数字」护栏；无密钥 / 出网失败 / 模型报错 / 护栏拦截 / 无 active 目标 / 检索为空 → **一律退回既有 A1–A6 模板**（模板逻辑一行不删）。

`compose` 之外的**帧切分、`AssistantController` 的 SSE 分帧推送、DTO、前端、多轮裁剪全部不动**。无表结构变更、无 `data.sql` 变更、对 `goal`/`check_in` 零写入（向量只落独立文件）。**唯一新增依赖**是 Spring AI Alibaba（推翻 D3，须经 ADR-0004）。

## 1. 契约对照

### 1.1 对 baseline 第 1 节（已固化事实）

| 条目 | 结论 | 说明 |
| --- | --- | --- |
| 1.1 目标数据模型 | **遵循** | 灌注只**读**既有字段（`title`/`description`/`mini_action`/`anchor`/`status`/`created_at`/`archived_at`），不新增、不修改字段。 |
| 1.2 主目标选取口径 | **遵循** | 无 active 目标的短路判定仍复用 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user","active")`；不改口径，无 4.2 连带修订。灌注可读全部目标（含归档）作为事实文档，但「主目标」语义不变。 |
| 1.3 统计口径 | **遵循** | 进度事实经既有 `StatsService`/`ProgressService` 产出，**不新定义完成率/应打卡日**；喂给模型的是既有 DTO 的数字，不另算一套。 |
| 1.4 打卡记录 | **遵循** | 打卡事实经既有 `CheckInRepository` 查询（复用 `findByGoalIdAndActualDateBetweenAndStatus` 等），**不新增仓储方法**；补签判定沿用「`recorded_at` 晚于 `actual_date`」既有口径。 |
| 1.5 已占用 schema 名 | **遵循（无新增）** | 本变更**不新增任何对外 DTO**（`AssistantFrame`/`AssistantAskRequest`/`AssistantTurn` 不变）；`Document`/`SearchRequest` 等是 Spring AI 内部类型，不进 `/v3/api-docs`。无撞名风险。 |
| 1.6 可空字段约定 | **不适用** | 无新 DTO，无新可空字段。 |
| 1.7 端点命名惯例 | **遵循（无新增）** | 复用 `POST /api/home/assistant/reply`，不加端点。灌注/刷新是内部行为，**不暴露新端点**（YAGNI）。 |
| 1.8 运行环境事实 | **遵循 + 一处新增** | 端口/数据源/`spring.sql.init`/springdoc 版本不改；**新增** `spring.ai.dashscope.*` 配置块（密钥走 env）。向量文件默认落 `./data/`，与 DB 初始化互不影响。测试仍用随机端口，不占 8080。 |
| 1.9 日期与时区 | **遵循** | 事实文档里的日期语义沿用既有服务产出的 `LocalDate`/天数整数；不引入新时区处理。指纹用 `recorded_at`/`archived_at` 只做「是否变化」比较，不做跨时区展示。 |
| 1.10 展示禁令 | **遵循（新增强制护栏）** | 模型输出**必须**过禁词护栏（「漏/连续/坚持/加油/失败/streak」+ streak 类数字）；违规即丢弃退回模板。system prompt 同步约束语气（事实陈述、不鸡汤/催促/羞辱）。**不新增任何例外条款。** |
| C1 / C2 / C3 | **遵循** | 目标 DTO、主目标口径、应打卡日起点全部沿用已定稿值。 |
| C4 / C5 / C6 / C7 | **遵循 / 不适用** | 无 query 参数（复用 POST + body）；`LocalDate` 语义；不新增端点；spec delta 只改 `ai-planning-chat` 一份，当前无并发在途提案，无串行冲突。 |

### 1.2 推翻前置决策 D3（必须显式记录）

baseline 第 3.1 节 **D3「目标体检不引入 Spring AI」** 与 `project.md` 第 20 行「Spring AI 当前不引入」、第 25 行「AI 自由聊天…范围外」是本变更要**推翻/修订**的上位约束。处理：

- D3 的原始语境是「目标体检」，本变更是「助手回答生成」，且用户本轮明确授权接真模型；D3 对**目标体检**仍有效（体检不改），仅**助手**这一处引入 Spring AI。
- 须经 **ADR-0004** 记录该决策反转（含降级方案，满足 ADR-0002「须含降级方案」的前置条件），并在归档时把 baseline 第 3 节标注「D3 就助手范围被本变更推翻」、追加 **v10** 修订记录、修订 `project.md` 第 20/25 行。**这些是文档修订，不写业务代码，随 apply/archive 落地。**

### 1.3 对 parallel-dev-contract

| 条款 | 结论 | 说明 |
| --- | --- | --- |
| 1.x DTO/命名、9.x 函数名 | **遵循（无新增）** | 不加端点、不加 DTO、不加前端函数；`askAssistant` 冻结不变。 |
| 4 响应信封 / 5.1 错误分支 / 5.2 前端映射 | **遵循（无新增）** | 帧契约与失败文案「发送失败，请重试」不变；后端异常仍不外泄堆栈/SQL/内部类名，降级路径对前端透明（仍是合法的 chunk+end 流）。 |
| 8.x 枚举 | **遵循（无新增）** | `role`/`type` 枚举不变。 |
| 10.x Mock 与快照 | **遵循** | 契约源仍是 `/v3/api-docs`；因无 DTO/端点变化，`openapi.json` 与 `api-schema.d.ts` 预期**零 diff**，仍重导一次核对（tasks 有专项）。后端单测用 Mockito mock Spring AI 接口，不出网。 |

## 2. 依赖与配置

### 2.1 Maven 依赖（唯一新增，推翻 D3）——已 spike 敲定

**T3 spike 实测结论（2026-12-08）**：`spring-ai-alibaba-bom` 1.1.2.3 **并不管理** `spring-ai-alibaba-starter-dashscope`（它只管 graph/agent/nacos 等模块），故 starter 必须写**显式版本**；Spring AI 核心（`spring-ai-model`/`client-chat`/`rag`/`vector-store`）**1.1.2** 由 starter 传递带入，**无需**另引 `spring-ai-bom`。已落盘的 `pom.xml`：

```xml
<properties>
  <spring-ai-alibaba.version>1.1.2.3</spring-ai-alibaba.version>
</properties>
<dependencies>
  <dependency><!-- 百炼：对话 + 嵌入 + 向量（含 SimpleVectorStore）自动配置 -->
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-starter-dashscope</artifactId>
    <version>${spring-ai-alibaba.version}</version>
  </dependency>
</dependencies>
```

- **R1 版本兼容已退休**：Spring Boot **3.5.0** + Spring AI 核心 **1.1.2**（传递）+ Spring AI Alibaba **1.1.2.3** 共存，`mvn -o clean test` **BUILD SUCCESS / 168 例全绿**；传递带入的 `spring-webflux 6.2.7` / `reactor-core 3.7.6` 未把本 MVC 应用带偏（DispatcherServlet 在，仍走 Servlet 栈）。
- **plan B（未触发，留档 ADR-0004）**：若日后升级致 Alibaba starter 与 Boot 不兼容，回退 **DashScope OpenAI 兼容模式**——核心 `spring-ai-starter-model-openai`，`base-url=https://dashscope.aliyuncs.com/compatible-mode/v1`、同一把百炼密钥、chat=`qwen-plus`、embedding=`text-embedding-v3`。

### 2.2 配置与「无密钥安全启动」（硬验收项）——已 spike 敲定

```yaml
spring:
  ai:
    dashscope:
      api-key: ${DASHSCOPE_API_KEY:sk-not-configured}   # 占位默认（spike 已落盘）；真密钥只从环境变量来，绝不入库/入 git
      chat:      { options: { model: qwen-plus } }        # 型号随 T8 落盘；本 spike 仅靠上一行占位即已能启动
      embedding: { options: { model: text-embedding-v3 } }
assistant:
  rag:
    vector-file: ${ASSISTANT_VECTOR_FILE:./data/assistant-vector-store.json}
    top-k: 4
```

- **R2 实测根因**：空密钥下 `DashScopeAgentAutoConfiguration#dashScopeAgent` 在**启动时**急切构造并抛 `IllegalArgumentException: DashScope API key must be set`；`spring.ai.model.chat=none` 关不掉 **agent** 自动配置，故原设想的该缓解**无效**。
- **实测有效解（已落盘）**：给 `spring.ai.dashscope.api-key` 一个**占位默认** `sk-not-configured`——所有 DashScope 自动配置 bean 因此能构造成功（构造只校验非空、不出网），上下文正常加载；未用到的 agent/image/audio bean 虽被创建但**永不触发调用**，无害。
- **门控判据修正**：因 `spring.ai.dashscope.api-key` 现恒非空，`RagConfig` 的 `@ConditionalOnExpression` 必须改判**环境变量** `DASHSCOPE_API_KEY`：`@ConditionalOnExpression("!'${DASHSCOPE_API_KEY:}'.isEmpty()")`。无真密钥→`VectorStore`/`RagReplyGenerator` bean **不创建**→`AssistantService` 经 `ObjectProvider` 取空→`ragEnabled=false`→`compose` 走模板；占位 bean 不参与 RAG 路径。

## 3. 向量库与持久化

- `SimpleVectorStore.builder(embeddingModel).build()` 手工声明为 `@Bean`（非 starter 自动装配）。**bean 方法返回具体类 `SimpleVectorStore` 而非接口 `VectorStore`**——因 `KnowledgeBaseService` 需调 `save`/`load` 做文件持久化，而这两个方法不在 `VectorStore` 接口上。面向接口不因此打折：`RagReplyGenerator` 仅依赖 `VectorStore`（`add`/`similaritySearch`），换独立向量库时只改 `KnowledgeBaseService` 的持久化胶水（见下条与 ADR-0004）。
- **持久化**：启动时若 `vector-file` 存在则 `load(file)`；灌注后 `save(file)`。`./data/` 加进 `backend/.gitignore`（向量不入库、不进 git）。
- **上线换库路径**（回应用户「是否影响部署」）：换成 PgVector/Milvus/Redis 时，删掉这个 `@Bean` 与 save/load 胶水、加对应 starter 与配置即可，`KnowledgeBaseService`/`RagReplyGenerator` 里对 `VectorStore.add` / `similaritySearch` 的调用**一行不改**。本变更**不引入**任何独立向量库依赖（YAGNI），只把这条路径写进 ADR-0004。

## 4. 知识库灌注（`KnowledgeBaseService`）

**数据源＝既有只读服务，不另立查询（DRY + 模块依赖检查）**：`GoalService`/`GoalsResponse`（目标含归档）、`StatsService`（近况打卡事实）、`ProgressService`（进度）、`ReviewService`（最新周度小结）、`RejoinService`（归队状态）。把它们已 spec 化的产出**格式化成少量「事实文档」**（`Document`，带 `metadata`：`type`、`goalId`），而非逐行灌打卡。

事实文档示例（措辞为内部语料，不直接对用户展示，故不受 1.10 禁词约束；**约束只作用于模型对外输出**）：
- `目标事实`：「目标『{title}』，状态 {status}，最小动作『{miniAction}』，锚点『{anchor}』，创建于 {createdAt}。」
- `近况打卡`：「『{title}』近 7 天打卡 {checkedDays}/{dueDays} 天，最近打卡日期 {dates}。」（复用 A3 口径的 `dueDays`/`checkedDays`）
- `周度小结`：「上周（{weekStart}~{weekEnd}）：{whatHappened}；可能原因：{possibleWhy}；下周试试：{tryNext}。」
- `进度/归队`：当前完成率、是否处于归队态等既有 DTO 值。

**指纹增量刷新（省 token）**：指纹 = `check_in` 行数 + `max(recorded_at)` + `goal` 行数 + `max(created_at)` + `max(archived_at)`（用既有仓储的 count/查询，必要时**只读**）。启动或每次 `compose` 前比对指纹：变化才重灌（重灌即对变化后的事实文档重新 `add`，`SimpleVectorStore` 全量重建成本极低，因数据量小）。指纹与向量一起持久化，重启不重复 embedding。

**零写入护栏**：灌注全程只读 `goal`/`check_in`，只写 `./data` 下的向量文件。集成测试断言灌注前后 `goal`/`check_in` 行数与内容不变（复用现有「只读不写库」测试口径）。

## 5. 检索与生成（`RagReplyGenerator`）

- **检索**：`vectorStore.similaritySearch(SearchRequest.builder().query(message).topK(4).build())` → 取回最相关事实文档文本。
- **prompt 组装**（system + user）：
  - system：中文作答；**只用提供的事实**，不编造；**2–3 句、≤80 字**（约束前端逐字节奏总时长，见 O4）；语气事实陈述、温和，体现「断了不算输、回来接着算」；**禁止**出现「漏/连续/坚持/加油/失败/streak」与任何连续天数/streak 数字；不鸡汤、不催促、不羞辱。
  - user：`【已知事实】\n{检索到的文档}\n【对话历史】\n{裁剪后历史}\n【本次提问】\n{message}`。历史裁剪**沿用现规格**（最后 10 条、单条 ≤500 字、非法 role 忽略）。
- **生成**：`ChatClient`/`ChatModel` 的 `.call()` 取**全文**（非流式）。理由见「关键取舍」——现有帧管道 + 前端固定节奏已足够，`.call()` 让控制器与前端零改动。
- **检索为空 / 无 active 目标**：不交给模型（避免凭空生成），直接短路到模板（A1 无目标引导 / A6 兜底）。

## 6. 输出护栏与降级

**护栏（`ForbiddenOutputGuard`）**：扫描生成文本，命中禁词（`漏/连续/坚持/加油/失败/streak`，大小写无关）或 streak 类数字模式 → 判违规。违规**丢弃模型回答**，退回模板。（禁词集与 `ai-planning-chat` 措辞审计同源，DRY：抽一处常量供模板审计测试与护栏共用——这是第 3 次出现同语义，符合「三次才抽象」。）

**降级矩阵（全部退回既有 A1–A6 模板，模板逻辑一行不删）**：

| 触发 | 处理 |
| --- | --- |
| 无密钥（`ragEnabled=false`） | 直接走模板（bean 不存在） |
| 无 active 目标 | 短路 A1 模板（不进 RAG） |
| 检索为空 | 短路 A6 兜底模板 |
| embedding / 检索 / 模型调用抛异常（出网失败、超时、限流、5xx） | catch 后走模板；异常**不外泄**堆栈/SQL/内部类名 |
| 生成文本未过护栏 | 丢弃 + 走模板 |

**compose 新流程（伪码，签名与返回 `List<AssistantFrame>` 不变）**：

```
compose(today, message, history):
  goal = 主目标查询()
  if goal == null:            return 模板A1            // 短路，保留现行为
  if !ragEnabled:             return 模板A2..A6(message, history, goal)   // 现有关键词分派，原样保留
  try:
     kb.ensureFresh(goal)                              // 指纹刷新，只读 DB
     facts = kb.retrieve(message, topK)
     if facts.isEmpty():       return 模板A6(goal)
     answer = rag.generate(message, facts, history)
     if guard.isClean(answer): return answer            // 交给既有 split() 分帧
     else:                     return 模板A2..A6(...)   // 护栏拦截
  catch any:                  return 模板A2..A6(...)     // 出网/模型失败
```

> `split()`（按句末标点分帧）、`AssistantController`（120ms 分帧推送）、前端逐字节奏**完全不变**：RAG 只产出「一段完整回复文本」，与模板产出物同形态，天然接入既有帧管道。

## 7. 端点与流式（不变）

`POST /api/home/assistant/reply` 的路径、请求体、`text/event-stream` 响应、`AssistantFrame{type,text}` 帧契约、空 message→400、只读不写库——**全部不变**。`AssistantController` 不改。唯一变化是 `AssistantService.compose` 内部产出的文本来源。

## 8. 前端设计（零改动）

- `assistantApi.ts` / `AssistantPage.tsx` / `BottomNav.tsx` / `App.tsx` **不改一行**：帧契约、失败文案、逐字节奏（1100ms 思考 + 55ms/字 + 260ms 句间）、在途禁用、失败重试、空态全部沿用。
- 模型回答可能比模板长/慢：`正在想…` 呼吸覆盖生成等待期（前端在收到首个 chunk 前一直显示等待提示），O4 的「≤80 字」约束把逐字总时长控制在合理范围。
- **验证**：`npm test`（20 文件）+ `npm run build` 绿；`npm run gen:api` 后 `api-schema.d.ts` 与 `openapi.json` **零 diff**（无 DTO/端点变化）。若出现 diff，说明后端意外改了对外契约 → 停下回本 design 修订。

## 9. spec delta（C7，apply 阶段 T1 落盘到本变更目录 `specs/`）

**修改 `specs/ai-planning-chat/spec.md`**（只动回答生成相关，其余 Requirement 原样保留）：

1. **改写** Requirement「回复规则分派（固定模板，按序命中第一条即停）」→「回复生成（RAG 接地 + 模板兜底）」：系统 SHALL 在启用 RAG 时检索 topK 事实文档、组装 prompt、调用对话模型生成回答；A1–A6 固定模板 SHALL 保留为**兜底**（其规则表与 Scenario 整体保留，标注为 fallback）。帧契约、整句切段 Scenario **不变**。
2. **新增** Requirement「知识库灌注与刷新」：KB SHALL 由既有只读服务的真实数据构造；灌注 SHALL NOT 写 `goal`/`check_in`；刷新 SHALL 由数据指纹驱动；向量 SHALL 持久化到本地文件。配 Scenario：灌注前后 DB 行数不变、指纹未变时不重复 embedding、无密钥时不灌注。
3. **新增** Requirement「检索接地」：回答 SHALL 基于检索到的事实；无 active 目标 SHALL 短路 A1；检索为空 SHALL 短路兜底模板（不凭空生成）。
4. **新增** Requirement「输出护栏」：生成文本 SHALL NOT 含禁词与 streak 类数字；违规 SHALL 丢弃并退回模板。配 Scenario：模型吐「连续」→ 退回模板、页面不出现该词。
5. **新增** Requirement「降级」：枚举四路触发（无密钥/异常/护栏/无目标或空检索）SHALL 退回模板；降级 SHALL NOT 外泄堆栈/SQL/内部类名；SHALL 仍产出合法 chunk+end 流。
6. **不动**：助手入口与面板、流式端点与请求契约、逐段呈现与在途/失败态、多轮上下文携带与裁剪、助手文案与视觉约束。

其余能力规格（`homepage-*`、`weekly-review`、`api-type-alignment`、`visual-theme`、`http-server`）**不改**。

## 10. 契约文档同步（apply/archive 落地，非代码）

| 文档 | 追加/修订 | 内容 |
| --- | --- | --- |
| `docs/adr/0004-引入Spring-AI与RAG知识库.md` | 新增 | 记录推翻 D3、选型（百炼/通义千问 + SimpleVectorStore）、降级方案、版本兼容 plan B、上线换向量库路径 |
| `shared-contract-baseline.md` | 第 3 节 + 第 6 节 **v10** | 标注 D3 就助手范围被推翻；v10 记录引入 Spring AI、密钥走 env、无新 schema/端点、1.10 护栏强化 |
| `project.md` | 第 20 / 25 行 | Spring AI 由「不引入」改为「已引入，限助手 RAG，可降级」；边界澄清本助手为受限接地生成，非「AI 自由聊天」 |
| `AGENTS.md` | 技术栈 / 后端接口说明 | 后端依赖新增 Spring AI；助手回答来源由「固定模板」更新为「RAG + 模板兜底」 |
| `openspec/contracts/openapi.json` / `frontend/src/lib/api-schema.d.ts` | 核对 | 预期零 diff；重导一次确认无意外契约变化 |

## 11. 关键取舍

| 取舍点 | 选择 | 理由 |
| --- | --- | --- |
| 向量库 | `SimpleVectorStore` 本地文件，非独立 DB | 单用户数据量极小；面向 `VectorStore` 接口，上线换库是配置级改动；不提前引入 DB 依赖（YAGNI） |
| 生成方式 | 模型 `.call()` 取全文 + 既有分帧，非 token 级真流式 | 控制器与前端零改动；前端固定逐字节奏本就重排输出，真 token 流式收益不抵改造风险 |
| 语料来源 | 复用既有只读服务的产出，不另立查询/不逐行灌打卡 | DRY + 模块依赖检查；控制 embedding token 成本 |
| 刷新策略 | 数据指纹增量，向量持久化 | 按 token 计费，避免每次提问重灌 |
| 模板去留 | **完整保留**为兜底，不删 | `project.md` 第 33 行硬要求 AI 降级；且是无密钥/离线测试的绿色基线 |
| 无 active 目标 / 空检索 | 短路模板，不进模型 | 防止无事实支撑时模型幻觉 |
| 禁词集 | 与措辞审计共用一处常量 | 第 3 次出现同语义，符合「三次才抽象」 |
| 新端点 | 不加（灌注/刷新为内部行为） | 无外部消费方，加端点属 YAGNI |

## 12. 风险

1. **R1（高）版本兼容**——✅ **已退休（T3 spike，2026-12-08）**：Boot 3.5.0 + Spring AI 核心 1.1.2（传递）+ Alibaba 1.1.2.3，`mvn -o clean test` BUILD SUCCESS / 168 全绿。plan B（OpenAI 兼容模式）未触发，留档 ADR-0004。
2. **R2（中）无密钥拒绝启动**——✅ **已退休（T3 spike）**：根因＝`DashScopeAgentAutoConfiguration` 启动即校验密钥非空；解法＝`spring.ai.dashscope.api-key` 占位默认 `sk-not-configured`（bean 能构造、不出网），RAG 门控改判 `DASHSCOPE_API_KEY` 环境变量（详见 2.2）。无密钥时 168 例全绿、上下文正常加载。
3. **R3（中）模型输出违反展示禁令**——护栏 + system prompt 双保险；护栏命中即退回模板；单测覆盖「模型吐禁词→退回」。
4. **R4（中）真机端到端需要真实密钥且产生 token 费用**——自动化测试全用 mock 离线跑；真机冒烟（T13）需用户在环境变量里提供密钥（**不在聊天/仓库中传递**），冒烟用例尽量少而准，控成本。
5. **R5（低）向量文件与 `spring.sql.init:always` 的种子态漂移**——向量文件独立于 DB；冒烟造数后须同时恢复 DB 种子态与删除/重建向量文件，避免脏语料。
6. **R6（低）回答变长拖慢前端逐字节奏**——O4 的「≤80 字」system 约束 + 必要时调 topK/长度；不改前端节奏常量（那属另一变更）。

## 13. 模块依赖检查（动手前已完成）

- 依赖模块：`goal`（主目标口径 1.2/C2、字段语义见 `homepage-goals-tab` + baseline C1）、`check_in`（done 口径 1.4）、`homepage-progress-summary`/`homepage-progress-tab`（`StatsService`/`ProgressService` 产出）、`weekly-review`（`ReviewService` 产出）、`homepage-rejoin-banner`（`RejoinService` 产出）、`ai-planning-chat`（帧契约、多轮裁剪、措辞与视觉禁令、逐段呈现）、`api-type-alignment`（类型只来自生成物）、`visual-theme`（禁词/展示禁令）。以上均已通读现文本；本 design **未另定任何被依赖模块的数据格式**，灌注一律消费其既有 DTO。
- 被依赖模块**无需修订**：只读其产出，不改字段与口径。
- 并发冲突：`openspec/changes/` 根目录当前无其他在途提案，`ai-planning-chat` 只由本变更修改，无需串行协调。
