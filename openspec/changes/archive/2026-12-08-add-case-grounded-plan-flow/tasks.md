# Tasks: add-case-grounded-plan-flow

> 前置：三件套经用户确认后才写实现代码；每个行为任务走 TDD（RED→GREEN→REFACTOR），RED 须真实失败输出。
> 密钥安全：`DASHSCOPE_API_KEY` 只从环境变量读，绝不入代码/配置默认值/测试/日志/git；自动化测试恒无密钥、离线、零 token。
> 零新写库：执行复用既有 goals create/archive；案例/草案/提案全程只读业务表。
> 前置依赖：`add-assistant-rag-knowledge-base` 已于 2026-12-08 归档，前置已满足；本变更复用其检索/灌注/护栏/脱敏。

## A. 案例知识库（TDD）

- [x] T1 案例语料 + CaseLibraryService：先写 `CaseLibraryServiceTest`（mock VectorStore）——断言案例由 classpath `rag-cases/cases.json` 构造为 `case-<id>` 文档（metadata type=case）、一条案例一篇不切块；案例指纹未变不重复 embedding/add、变化才重灌；重启 load 不重复 embedding；灌注不写业务表。运行 RED。再实现 `CaseLibraryService` + 初版 6–8 条自制案例（措辞无禁词/无 streak 数字）。
  验收：单测全绿；案例措辞审计通过；只读断言落。
- [x] T2 案例向量库 bean + 门控：先写配置测试——有密钥时 `caseVectorStore` bean 存在、无密钥不存在；持久化路径 `./data/assistant-case-store.json` 绑定。运行 RED。再扩 `RagConfig` 加 `caseVectorStore` bean（复用既有 `@ConditionalOnExpression` 门控）；确认 `data/` gitignore 覆盖新文件。
  验收：两密钥状态 bean 断言绿；新向量文件不被 git 跟踪。

## B. 草案与提案（TDD）

- [x] T3 计划草案生成器 + 端点：先写测试——检索配额＝案例 top3 + 事实 top2（两库独立调用）；prompt 含案例+事实+目标；过护栏返回模型文本；护栏拦截/异常/无密钥/案例检索空→内置简版计划；`goalText` 空→400、>500 截断；SSE 帧契约 chunk+end、整句切段；只读不写库。运行 RED。再实现生成器 + `POST /api/home/assistant/plan/draft`。
  验收：单测+集成全绿；降级矩阵草案列全覆盖；帧契约与 reply 一致。
- [x] T4 计划提案生成 + 解析 + fallback：先写测试——模型 JSON 四字段解析+校验（title 非空、≤255）+过护栏→返回；解析失败/异常/无密钥/护栏不过→确定性映射（title=goalText、description=planText、miniAction/anchor=null）；willArchive 有 active→{id,title}、无→null；只读不写库。运行 RED。再实现 `POST /api/home/assistant/plan/proposal` + DTO。
  验收：单测+集成全绿；确定性 fallback 与 willArchive 断言落。

## C. 前端两段确认与执行（TDD）

- [x] T5 计划流程 UI + 确认卡片：先写组件测试——「制定计划」入口→输入态→draft 逐字上屏+卡片[确认计划][再改改]；确认→proposal 提案卡片（四字段+归档提示）+卡片[确认执行][取消]；取消/再改改回输入态不写库；卡片只用既有 token/字阶。运行 RED。再实现 AssistantPage 计划态 + assistantApi 两调用。
  验收：组件测试全绿；视觉不越界；无自动执行。
- [x] T6 执行编排 archive+create：先写测试——第二次确认后 willArchive 非空先 archive 再 create；willArchive=null 仅 create；create 失败而 archive 已成功→提示重试创建、不静默半落地；未确认不触发任何写。运行 RED。再实现执行编排（复用既有 goals 接口）。
  验收：编排测试全绿；单目标约束与断签无损不被破坏；未确认零写。

## D. 类型、回归、收尾

- [x] T7 类型生成 + 契约：起后端 `gen:api` 重新生成 `api-schema.d.ts`（新 4 schema + 2 path），提交生成物；前端 test+build 绿；baseline 升 v11 记录新端点/schema。
  验收：生成物含新 DTO；前端零手写字段；baseline 版本递增。
- [x] T8 集成 + 降级矩阵 + 全量回归：补集成测试覆盖降级矩阵全行（无密钥/异常/护栏/检索空/无 active）与只读不写库；`mvn -o clean test` 全绿 + 前端 test/build 绿；派 code-reviewer 审查，严重/中等项本变更内 TDD 修完。
  验收：全量数字有输出为证；审查发现修完再复审。
  证据：PlanRagDegradationApiTest 7/7（RAG 启用态降级矩阵）；修复后全量后端 259/259（case-t8-full2.log）、前端 245/245 + build 绿；首轮审查 S1/M1/M2/M3 均已 TDD 修完（case-fix-red/green.log），复审通过；轻微项留档：案例重灌不清理已删案例（静态语料 v1 无影响）、归档网络歧义分支（超规格，逃生口为取消重走）、计划流排播期 chat 空占位行可能闪现第二个等待提示（纯展示瞬态）、substring 截断代理对边界（与既有口径一致）。
- [x] T9 文档同步：ai-planning-chat / api-type-alignment / visual-theme spec delta 合入准备、project.md / AGENTS.md / baseline 口径一致。
  验收：四处文档无矛盾。
  证据：三份 delta 落盘变更目录 specs/（ai-planning-chat 增 6 个 Requirement、api-type-alignment 增 2 个 Scenario、visual-theme 增计划确认卡片 Scenario）；baseline v11（17 端点 / 4 新 schema）与并行契约 v1.4（9.1 冻结表 17/16）同步；project.md / AGENTS.md 补案例接地规划口径；契约快照重导（17 paths + 4 schema，node 校验输出为证）。
- [x] T10 真机冒烟（需用户密钥）：带密钥走完整流程（输入目标→草案→确认→提案→确认→执行归档+创建），留截图与证据；无密钥复跑确认降级仍可走完；冒烟后 DB 恢复种子态、向量文件清理。
  验收：截图存 `验收截图/`；密钥未入留痕；DB 行数复原。
  证据：① 无密钥降级全流程六步全中（plan-smoke-01…06）；② 带密钥真模型全流程五步全中且**未降级**（plan-key-01…05）：草案为案例接地现写文案（最小动作「翻开书读一段」、锚点「吃完早饭之后」），提案四字段具体值（把书读起来 / 每天阅读习惯养成 / 翻开书读一段 / 吃完早饭之后）+ 归档提示《每天背单词》，执行后目标页核对新 active + 旧归档；两轮禁词扫描均 0 命中；③ 密钥安全：用户自行终端粘贴启动，日志 sk- 明文扫描 0 命中；④ 冒烟前清理前次会话残留、两轮冒烟后 DB 均复原种子态（1 active / 0 打卡 / 0 提醒），打卡零改动证实断签无损；⑤ 向量文件（事实库 + 案例库及指纹旁文件）冒烟后已清理。
- [x] T11 归档（**待用户验收后才可执行，未获明确确认前保持未勾选**）：合入 specs、移动变更目录至 archive。
  验收：用户明确「已验收、可归档」后执行；先合 specs 后移目录。
  证据：用户 2026-12-08 明确「上一份改动可以归档了」；三份 delta 合入 openspec/specs/ 后目录移至 archive/2026-12-08-add-case-grounded-plan-flow/。