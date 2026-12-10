# 提案：助手接入真模型 + RAG 知识库（基于平台真实数据回答）

> **状态**：待用户确认。确认前不写任何实现代码。
> **调研结论**（本次 `/opsx:propose` 前置代码分析）：① 现有端点 `POST /api/home/assistant/reply` 的回答由后端**固定规则模板**生成（`AssistantService.compose` 的 A1–A6），已在读真实目标与近 7 天打卡事实，但**未接任何大模型**；② `backend/pom.xml` 与 `application.yml` 中**无任何 AI 依赖、无向量库、无密钥配置**；③ 流式是「先算完整回复、再按 120ms 分帧推送」，帧契约 `AssistantFrame { type, text }`；④ `ai-planning-chat` 规格白纸黑字写「不接入大模型……接入真模型随后续独立提案，**替换点仅为生成回复的内部实现**」——本变更即该预留的后续提案。
> **用户四项拍板**（本轮 brainstorming）：走**完整向量 RAG**（真模型 + 向量知识库）；**云端 API + 密钥**；厂商=**阿里云百炼 / 通义千问**（chat `qwen-plus` + embedding `text-embedding-v3`，单密钥 `DASHSCOPE_API_KEY` 全包）；向量库=**Spring AI `SimpleVectorStore` 本地文件**（面向 `VectorStore` 接口编程，上线可换独立库）。
> **上位约束**：本变更读 `goal` / `check_in` / stats / review，强制对照 `openspec/shared-contract-baseline.md`（现 v9）；并**推翻其 D3「不引入 Spring AI」与 `project.md` 第 20 / 25 行边界**，须连带修订（见 Impact），属用户明确授权的边界变更。

## Why

现在的助手看着像 AI，其实是**关键词匹配 + 六条写死的话术**。你说「我最近是不是有点懈怠」，它只会命中「进度」那条模板，把「近 7 天打卡 X / N 天」套上来——它并不真的听懂你，也无法把「你的目标 + 你最近的打卡 + 上周的归因小结 + 当前进度」这些**散在各处的真实数据**综合起来给一个贴合你处境的回答。

产品名叫「AI 目标打卡助手」，代号 Good Plan，产品方案里本就把 Spring AI（目标拆解 + 归因话术，可降级）列为技术栈的一环，只是当初为了先把交互链路跑通而**刻意推迟**（前置决策 D3、ADR-0002）。现在链路、帧契约、多轮裁剪、前端节奏都已定稿并归档，正是替换「回答生成」这一步的时机——**其余一行不动**，只把 `compose` 内部从模板换成「检索真实数据 → 交给通义千问生成 → 护栏 + 兜底」。

RAG（检索增强生成）的价值正在于此：回答**基于你自己的真实数据**、可溯源、不凭空编，且因为喂给模型的是检索到的事实而非放任自由发挥，配合输出护栏与模板兜底，仍能守住项目「不羞辱、不鸡汤、断签无损」的措辞底线。

## What Changes

1. **引入 Spring AI（Alibaba DashScope starter）与 BOM**：`pom.xml` 新增依赖；密钥只走环境变量 `DASHSCOPE_API_KEY`（或 `AI_DASHSCOPE_API_KEY`），**绝不写进仓库/代码/git**。**无密钥时自动禁用 RAG**（不创建 chat / embedding bean），后端照常启动、助手退回模板——这既是硬要求的兜底，也让全部自动化测试**离线、零成本**可跑。
2. **新增本地文件向量库**：用 Spring AI `SimpleVectorStore`（面向 `VectorStore` 接口编程），向量持久化到本地文件并 `gitignore`；**上线若要换独立向量库（PgVector/Milvus/Redis），改配置 + 删一小块存/读文件胶水即可，核心 RAG 逻辑不动**。
3. **新增知识库灌注**：把用户真实数据——目标（含归档）、近况打卡事实、当前进度、最新周度归因小结、归队状态——**经既有只读服务**整理成少量「事实文档」，转向量入库。用「数据指纹」（如 `check_in` 行数 + 最大 `recorded_at`、`goal` 行数 + 最大 `archived_at`）判断是否需要重灌，**只重算变化部分**，日常提问几乎不额外花 embedding 的 token。
4. **回答生成从模板换成 RAG**：按本轮提问做向量相似度检索（topK）→ 把检索到的事实文档 + 裁剪后的历史 + 本轮提问组装进 prompt → 交通义千问生成 grounded 回答（`.call()` 非流式取全文）。
5. **输出护栏**：模型回答若含禁用词（「漏 / 连续 / 坚持 / 加油 / 失败 / streak」）或 streak 类数字 → **丢弃该回答，退回模板**（守住 baseline 1.10 展示禁令）。
6. **全链路降级**：无密钥 / 出网失败 / 模型报错 / 护栏拦截 → **一律退回现有六条模板**。现有模板逻辑**一行不删**，整体成为 fallback（满足 `project.md` 第 33 行「AI 降级」硬要求）。
7. **端点、帧契约、DTO、前端全部不变**：替换点只在 `AssistantService.compose` 内部；`openapi.json` 与 `api-schema.d.ts` 预期**零 diff**（仍跑一次 `gen:api` 确认）。
8. **契约与规格同步**（归档时落地）：修改 `ai-planning-chat`（回复生成 Requirement 改为「RAG 生成 + 模板兜底」，新增灌注 / 检索接地 / 输出护栏 / 降级 Requirement）；推翻 baseline D3 并追加 **v10**；修订 `project.md` 第 20 行（Spring AI 引入）与第 25 行边界（AI 自由聊天）；新增 **ADR-0004**；`AGENTS.md` 技术栈/依赖说明同步。

## 用户故事

- As a 设完目标的人，I want 问「我该从哪开始」时助手能结合我的目标、最小动作和最近打卡情况给具体建议，so that 不用自己把各处信息拼一遍。
- As a 想知道近况的人，I want 问「这周做得怎么样、为什么」时它能把打卡事实和上周归因小结综合起来回答，so that 得到的是贴合我处境的话，而不是一句套模板的数字。
- As a 用户，I want 就算 AI 服务挂了或我没配密钥，助手也照常能用（退回原来那套话术），so that 它永远不会卡死或白屏。
- As a 用户，I want 它绝不因为接了真 AI 就开始夸我「连续坚持 N 天」或说我「漏了几天」，so that 这仍然是个断签不被羞辱的地方。

## 边界清单

**In Scope**

| # | 内容 |
| --- | --- |
| 1 | Spring AI Alibaba DashScope 依赖 + BOM + `application.yml` 配置（env 密钥、chat/embedding 型号、无密钥禁用） |
| 2 | `SimpleVectorStore` 本地文件向量库（bean 声明、文件 save/load、gitignore、面向 `VectorStore` 接口） |
| 3 | 知识库灌注：从既有只读服务构造「事实文档」、数据指纹增量刷新、零 DB 写入 |
| 4 | 检索 + prompt 组装 + 通义千问生成（topK、输出长度约束） |
| 5 | 输出护栏（禁词 + streak 数字）与四路降级（无密钥 / 异常 / 护栏 / 出网失败 → 模板） |
| 6 | `AssistantService.compose` 接线（启用则走 RAG，否则/失败走既有模板；模板方法体保留） |
| 7 | ADR-0004、baseline v10、`project.md` 边界修订、`AGENTS.md` 同步、`ai-planning-chat` spec delta |
| 8 | 离线自动化测试（mock EmbeddingModel / ChatModel / VectorStore）+ 全量回归 + 前端零改动验证 |

**Out of Scope（本次明确不做）**

| 不做 | 理由 |
| --- | --- |
| 独立向量数据库（Milvus / PGVector / Redis） | 单用户本地数据量极小，`SimpleVectorStore` 足够；已面向 `VectorStore` 接口编程，上线要多副本时改配置即可换，属 YAGNI |
| 文档 / 外部知识入库（产品文档、习惯科学等） | 需求是「基于平台真实数据」，灌别的既跑题又费 token；要加随后续提案 |
| token 级真流式（`Flux`→SSE 桥接） | 现有帧管道 + 前端固定逐字节奏已够；模型 `.call()` 取全文后走既有分帧，前端零改动。真 token 流式要改控制器与前端节奏，收益不抵风险 |
| 新端点 / 新 DTO / 前端代码改动 | 帧契约与端点不变，替换点只在后端内部；前端仅回归验证 |
| 会话历史落库、多会话管理 | 沿用现规格：浏览器持有 + 后端裁剪（最后 10 条、单条 500 字），不落库 |
| 工具调用 / 让助手替用户创建或修改目标 | 助手全程只读、零写入；越权改目标违反产品边界 |
| 多用户 / 鉴权 / 限流 | 单用户本机运行（`dev-user`），后端规则禁止为此引入安全框架 |
| 生成中断 / 取消按钮、断线重连、流式续传 | 现规格未覆盖，触发不到；随后续提案评估 |

## 影响范围（Impact）

- **backend**：`pom.xml`（+ Spring AI BOM / Spring AI Alibaba BOM / `spring-ai-alibaba-starter-dashscope`）；`application.yml`（+ `spring.ai.dashscope.*`，密钥走 env，无密钥时 `spring.ai.model.chat/embedding=none` 保证安全启动）；新增 `assistant/rag` 包（向量库配置、`KnowledgeBaseService` 灌注、`RagReplyGenerator` 检索生成、`ForbiddenOutputGuard` 护栏）；改 `AssistantService.compose`（接线 RAG + 保留模板为 fallback）；`backend/.gitignore`（+ 向量文件目录）。**复用**既有只读服务与仓储，**不改任何仓储接口**；**无 `schema.sql` / `data.sql` 改动**；对 `goal` / `check_in` **零写入**（向量只落独立文件）。
- **frontend**：**零代码改动**。仅回归验证——`assistantApi.test.ts` / `AssistantPage.test.tsx` / `App.test.tsx` 全绿 + `npm run build` 绿；`npm run gen:api` 确认 `api-schema.d.ts` 与 `openspec/contracts/openapi.json` **零 diff**（无 DTO/端点变化）。
- **specs**：修改 `ai-planning-chat`（「回复规则分派（固定模板）」Requirement 改为「RAG 生成 + 模板兜底」，并新增知识库灌注 / 检索接地 / 输出护栏 / 降级四条 Requirement；帧契约、多轮裁剪、逐段呈现、视觉与措辞禁令等既有 Requirement **不动**）。其余能力规格对外契约不变。
- **契约 / 项目文档**：`shared-contract-baseline.md` **推翻 D3** + 追加 **v10**（记录引入 Spring AI、密钥与降级约束、无新 schema 名/端点）；`project.md` 第 20 行（Spring AI 由「不引入」改为「已引入，限助手 RAG，可降级」）与第 25 行边界（「AI 自由聊天」范围外 → 澄清本助手为「接地 + 护栏 + 兜底」的受限生成，非自由聊天）；新增 `docs/adr/0004-引入Spring-AI与RAG知识库.md`；`AGENTS.md` 技术栈与后端依赖说明同步。
- **破坏性变更**：对**前端与端点无破坏**（契约不变、前端零改）。对**项目既有决策有推翻**——D3 与 `project.md` 边界，属用户本轮明确授权，须经 ADR-0004 显式记录并同步 baseline/project.md。
- **安全**：密钥仅环境变量，绝不入库/入代码/入 git；向量文件 gitignore；错误响应仍不带堆栈/SQL/内部类名（沿用现规格）。

## 开放问题（待拍板，均不阻塞拆任务）

| # | 问题 | 影响 | 现稿取值 |
| --- | --- | --- | --- |
| O1 | 具体模型型号 | 回答质量与成本 | chat `qwen-plus` + embedding `text-embedding-v3`（可升 `qwen-max` / `text-embedding-v4`） |
| O2 | 灌注范围与「事实文档」粒度 | 检索质量与 embedding token 成本 | 目标(含归档) + 近况打卡事实 + 当前进度 + 最新周度小结 + 归队状态，整理成**少量 chunk**（不逐行灌打卡） |
| O3 | 向量文件位置、topK、相似度阈值 | 部署与检索召回 | `./data/assistant-vector-store.json`（gitignore）、topK=4、阈值用框架默认 |
| O4 | 回答长度上限 | 前端逐字节奏总时长（55ms/字） | system prompt 约束「2–3 句、≤80 字」，避免长回答拖成十几秒 |
