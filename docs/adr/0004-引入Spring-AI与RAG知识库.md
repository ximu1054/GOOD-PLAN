# 0004. 助手接入 Spring AI 与 RAG 知识库（就助手范围推翻 D3）

- 日期：2026-12-08
- 状态：已接受
- 关联：ADR-0001（技术栈选型，继续有效）、ADR-0002（第 38 行「Spring AI 本次不引入，待 AI 功能提案单独决策，须含降级方案」——本 ADR 兑现该预留）、ADR-0003（前端 UI 组件库选型）；变更 `add-assistant-rag-knowledge-base`

## 背景

助手能力（`ai-planning-chat`）当前由后端**固定规则模板 A1–A6** 生成回复：读真实目标与近 7 天打卡事实，按关键词命中一条模板。其 Purpose 明确「不接入大模型、不引入模型依赖与密钥；接入真模型随后续独立提案，替换点仅为生成回复的内部实现」。

模板的局限：只会六句话、不理解用户的具体问法、无法把同一个人的目标 / 近况打卡 / 周度小结 / 进度 / 归队状态综合起来做**接地**回答。用户本轮明确要求给助手加上 **RAG（检索增强生成）** 能力、基于平台真实数据作答，并拍板四项：① 走完整向量 RAG（真模型 + 向量知识库）；② 云端 API + 密钥；③ 厂商＝阿里云百炼 / 通义千问（DashScope）；④ 向量库先用**本地文件**（不装独立向量数据库）。

这与 `shared-contract-baseline.md` 第 3.1 节 **D3「目标体检不引入 Spring AI」**、`openspec/project.md` 第 20 行「Spring AI 当前不引入」/ 第 25 行「AI 自由聊天范围外」冲突，须显式推翻（**仅就助手范围**）。

## 决策

1. **就「助手回答生成」这一处引入 Spring AI**，经 Spring AI Alibaba 接入阿里云百炼（通义千问）：对话模型 `qwen-plus`、向量模型 `text-embedding-v3`，单密钥 `DASHSCOPE_API_KEY`（只从环境变量读，绝不入库 / 入 git / 入日志 / 入截图）。
   - **D3 仅就助手范围被推翻；「目标体检」仍不引入 Spring AI，D3 对体检继续有效。**
2. **版本（已 spike 实测敲定，2026-12-08）**：Spring Boot 3.5.0 + `spring-ai-alibaba-starter-dashscope:1.1.2.3`（**显式版本**——Alibaba BOM 1.1.2.3 不管理该 starter）+ Spring AI 核心 `1.1.2`（由 starter 传递带入，**未**另引 `spring-ai-bom`）。`mvn -o clean test` BUILD SUCCESS / 168 例全绿；传递带入的 `spring-webflux`/`reactor-core` 未把本 MVC 应用带偏。
3. **向量库＝`SimpleVectorStore` 本地文件**（默认 `./data/`，加进 `.gitignore`），业务代码面向 `VectorStore` 接口编程；**替换点严格限定在 `AssistantService.compose` 内部**（`ai-planning-chat` 规格预留处），帧切分 / SSE 分帧推送 / DTO / 前端 / 多轮裁剪全部不动，无表结构变更、对 `goal`/`check_in` 零写入。
4. **语料＝既有只读服务的真实数据**（目标含归档、近况打卡、进度、最新周度小结、归队状态），格式化为少量「事实文档」灌注，数据指纹增量刷新省 token；**不灌产品文档 / FAQ 等静态语料**（YAGNI）。
5. **降级方案（满足 ADR-0002「须含降级方案」前置条件）**：无密钥 / 无 active 目标 / 检索为空 / embedding·检索·模型调用异常 / 生成文本未过输出护栏 —— **一律退回既有 A1–A6 模板（模板逻辑一行不删）**；降级路径对前端透明（仍是合法 `chunk`+`end` 流），异常不外泄堆栈 / SQL / 内部类名。输出护栏强制过滤禁词（漏 / 连续 / 坚持 / 加油 / 失败 / streak）与 streak 类数字，与 `ai-planning-chat` 措辞审计**共用同一处常量**。
6. **无密钥安全启动**：`spring.ai.dashscope.api-key` 占位默认 `sk-not-configured`，让 DashScope 自动配置 bean 能构造（构造只校验非空、不出网）；**是否启用 RAG 由 `DASHSCOPE_API_KEY` 环境变量门控**（`RagConfig` 的 `@ConditionalOnExpression`）。未配密钥时助手等价于纯模板，全部自动化测试离线、零 token 成本。

## 被否决的备选

1. **维持纯模板（不引入 Spring AI）**：最省，但无法满足用户「基于真实数据接地回答」的明确诉求；模板不理解具体问法，正是本次要解决的核心局限。
2. **接真模型但直查数据库拼 prompt（不做向量检索）**：更轻，但用户明确选择完整向量 RAG；向量检索在「综合同一个人多源事实」上比裸拼更可控。（保留为将来可选的简化方向，非本次范围。）
3. **本地开源模型（Ollama 等）**：无密钥、可离线，但需本地 GPU / 大内存、部署重，与「本地单用户轻量工具」不符；用户选择云端百炼 token plan。
4. **现在就上独立向量数据库（PgVector / Milvus）**：单用户数据量极小，独立 DB 属过度工程（YAGNI）；面向 `VectorStore` 接口编程已把「上线换库」降为配置级改动，故先用本地文件、把上线的门留着而非焊死。
5. **token 级真流式**：控制器与前端要大改，而前端本就按固定节拍重排逐字输出，真流式收益不抵改造风险；故模型 `.call()` 取全文 + 复用既有分帧管道。

## 影响

- **依赖**：`backend/pom.xml` 新增 `spring-ai-alibaba-starter-dashscope`（唯一新增）；`application.yml` 新增 `spring.ai.dashscope.*` 与 `assistant.rag.*`。
- **上线换向量库路径**：换成 PgVector / Milvus / Redis 时，删掉 `SimpleVectorStore` 的 `@Bean` 与 save/load 胶水、加对应 starter 与配置即可，`KnowledgeBaseService`/`RagReplyGenerator` 对 `VectorStore.add` / `similaritySearch` 的调用**一行不改**。单实例 + 持久磁盘可直接用于生产；多副本 / 自动扩缩容才需独立向量库。
- **版本兼容 plan B（未触发，留档）**：若日后升级致 Alibaba starter 与 Boot 不兼容，回退 **DashScope OpenAI 兼容模式**——核心 `spring-ai-starter-model-openai`，`base-url=https://dashscope.aliyuncs.com/compatible-mode/v1`、同一把百炼密钥、chat=`qwen-plus`、embedding=`text-embedding-v3`。
- **契约零变化**：不新增端点、不新增对外 DTO，`openspec/contracts/openapi.json` 与前端 `src/lib/api-schema.d.ts` 预期零 diff。
- **文档同步**：`shared-contract-baseline.md` 追加 **v10** 并标注「D3 就助手范围被推翻」；`openspec/project.md` 第 20 / 25 行修订；`AGENTS.md` 技术栈与后端接口说明更新。
- **适用与失效条件**：本决策仅授权「助手回答生成」的接地增强。当①用户撤销云端密钥诉求、②百炼不可用且 plan B 亦不通、或③拟把 Spring AI 扩到「目标体检」等助手以外的范围时，须重开决策——体检引入 Spring AI **不在本 ADR 授权内**。
