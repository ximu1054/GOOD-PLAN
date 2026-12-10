# Design: add-case-grounded-plan-flow

## 0. 前置与依赖
- 建立在 `add-assistant-rag-knowledge-base` 之上（检索 / 灌注 / 护栏 / 降级 / 脱敏日志）；该变更已于 2026-12-08 归档（`archive/2026-12-08-add-assistant-rag-knowledge-base`），前置已满足。
- 执行复用 `homepage-goals-tab` 既有 `POST /api/home/goals` 与 `PUT /api/home/goals/{id}/archive`，**不新造写库端点**。
- 单进行中目标约束（D1）→ 执行 = 归档旧 + 创建新，二者均在用户**第二次确认**后才触发；归档不删打卡（断签无损）。

## 1. 案例语料与案例库
- 语料＝**自制案例**，classpath `backend/src/main/resources/rag-cases/cases.json`：数组元素 `{id, goalType, title, miniAction, anchor, cadence, why}`。初版 6–8 条覆盖常见目标类型；措辞遵守展示禁令（无禁词 / 无 streak 数字）。
- 组织＝一条案例一篇 `Document`（id `case-<id>`、metadata `type=case`），**不切块**（同事实库粒度）。
- **独立案例向量库** bean `caseVectorStore`（SimpleVectorStore），持久化 `./data/assistant-case-store.json`（`data/` 已 gitignore）。与事实库分离 → 检索配额硬保证、案例静态不随业务指纹抖动。
- 灌注 `CaseLibraryService.ensureCasesFresh()`：读 classpath → 案例指纹（内容串接 + 版本常量）→ 与旁文件指纹一致则跳过 embedding/add；变化才重灌；重启 load 不重复 embedding；无密钥不灌注。全程不写业务表。

## 2. 检索配额
- 草案：`caseVectorStore.similaritySearch(topK=3)` + 事实 `vectorStore.similaritySearch(topK=2)`，两库独立、互不挤占。
- 既有 reply 的事实 topK=4 **不变**。
- 案例检索为空 → 草案退内置简版计划（不交模型凭空写）。

## 3. 计划草案（plan/draft，只读）
- `POST /api/home/assistant/plan/draft`，body `{goalText}`（trim 空→400、>500 截断）；响应 SSE 同 reply 帧契约（chunk/end）+ 复用整句切段。
- prompt：system（中文 / 只用案例与事实 / 体现最小动作·锚点·断了不算输 / 禁词 / ≤120 字 3–4 句）+ user（【参考案例】+【你的近况】+【用户目标】）。
- 模型 `.call()` 取全文 → `ForbiddenOutputGuard` → 过则返回；不过 / 异常 / 无密钥 / 检索空 → 内置简版计划模板（15 秒最小动作示例 + 锚点引导 + 断了不算输）。只读不写库。

## 4. 计划提案（plan/proposal，只读）
- `POST /api/home/assistant/plan/proposal`，body `{goalText, planText}`；响应 JSON `PlanProposalResponse{title, description, miniAction, anchor, willArchive}`（第二次模型调用，把确认后的计划转结构化字段）。
- 模型 JSON 输出四字段（grounded 于 planText + 案例）→ 解析 + 校验（title 非空、各 ≤255）+ 过护栏；任一失败 → **确定性映射**：title=goalText（超 255 截断，保证执行阶段 create 可过，审查 S1 修复口径）、description=planText（与 goalText 同口径超 500 截断）、miniAction=null、anchor=null。
- `willArchive`：读当前 active 目标，有则 `{id,title}`、无则 null。只读不写库。

## 5. 两段确认与执行（前端编排）
- 助手面板加「制定计划」入口 → 目标输入态 → draft → 逐字上屏草案 + 卡片[确认计划][再改改]。
- 确认计划 → proposal → 提案卡片（四字段 + 若 willArchive 显示"将归档当前目标《X》并创建新目标"）+ 卡片[确认执行][取消]。
- 确认执行 → 顺序调：willArchive 非空先 archive，再 create。create 失败而 archive 已成功 → 提示"已归档旧目标但创建失败，请重试创建"，保留重试入口，不静默半落地。
- 取消 / 再改改 → 回输入态，不写库。**无自动执行**。
- 确认卡片只用既有 v2 token / 七级字阶，不新色相 / 不新增动效。

## 6. 降级矩阵
| 情形 | 草案 | 提案 | 执行 |
| --- | --- | --- | --- |
| 无密钥 / 模型或检索异常 / 护栏拦截 / 案例检索空 | 内置简版计划 | 确定性映射 | 正常（不依赖 AI） |
| 无 active 目标 | 正常生成 | willArchive=null | 仅 create |
降级不泄堆栈 / SQL / 类名 / 密钥；日志脱敏沿用 `redactSecrets`。

## 7. 契约与类型
- 新 schema：`PlanDraftRequest{goalText}`、`PlanProposalRequest{goalText,planText}`、`PlanProposalResponse{…}`、`ArchiveRef{id,title}`；可空字段 `@Schema(nullable=true, requiredMode=REQUIRED)`。
- 新 path：`/api/home/assistant/plan/draft`、`/api/home/assistant/plan/proposal`；`gen:api` 重新生成并提交；baseline 升 v11。

## 8. 取舍与被否方案
- 被否：单库 + metadata filter 分配额（SimpleVectorStore filter 支持不确定）→ 双库硬配额。
- 被否：外部自律书语料（版权 + 长文切块）→ 自制案例。
- 被否：执行=改当前目标（需新 update 端点）/ 仅无 active 时开放（老用户无用）→ 归档+创建复用（用户已拍板）。
- YAGNI：不做案例上传/管理 UI、不做自动执行、不做多目标、不预留 splitter。

## 9. spec delta 指引
- `ai-planning-chat` 增 Requirement：案例知识库灌注 / 检索配额 / 计划草案 / 计划提案 / 两段确认与执行复用 / 计划降级；既有 Requirement 整体保留。
- `api-type-alignment` 增新 DTO 生成约束；`visual-theme` 确认卡片 token 约束；baseline v11。