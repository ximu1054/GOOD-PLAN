# Tasks: add-plan-intent-offer

> 前置：三件套经用户确认后才写实现代码；每个行为任务走 TDD（RED→GREEN→REFACTOR），RED 须真实失败输出。
> 密钥安全：`DASHSCOPE_API_KEY` 只从环境变量读；自动化测试恒无密钥、离线、零 token（有钥匙路径用 mock ChatModel）。
> 归档串行：`add-case-grounded-plan-flow` 须先归档合入 specs，本变更 delta 以合入后 spec 为基线；本变更归档同样待用户验收确认。

## A. 后端意图识别与 offer（TDD）

- [x] T1 意图分类器 + 说法清单 + offer 帧：先写测试——`PlanIntentClassifierTest`（mock ChatModel）：答「是」→true、答「否」/空白→false、异常向上抛；`AssistantServiceTest` 增：无钥匙说法命中→offer 帧（chunk 问话 + end planOffer=true）、说法未命中→既有模板原样、`skipPlanIntent=true` 跳过识别、有钥匙分类器是→offer / 否→原管线 / 异常→原管线且 warn 脱敏、意图询问先于 A1（无 active 目标仍 offer）、offer 文案过禁词审计。运行 RED。再实现 `PlanIntentClassifier` + `RagConfig` bean + `AssistantService` 意图分支 + 两 record 加可空字段与 `offerEnd()` 工厂。
  验收：单测全绿；既有 A1–A6 与 reply 降级测试零改动通过（除帧 record 构造点连带）。
- [x] T2 reply 端点集成：先写集成测试——无钥匙说法命中 SSE 推问话 + 收尾帧 planOffer=true、未命中帧流原样；有钥匙（mock ChatModel）是/否/异常三行；skipPlanIntent=true 直走原管线；只读不写库；api-docs 两新字段表达 null 语义且进 required。运行 RED（字段/分支未实现）。再补齐使绿。
  验收：集成全绿；帧顺序契约断言落；契约暴露断言落。

## B. 前端询问与两出路（TDD）

- [x] T3 assistantApi 返回 planOffer + skip 发送：先写测试——askAssistant resolve `{planOffer:true/false}` 取自收尾帧；第四参 true 时 body 带 skipPlanIntent=true、缺省 false；帧解析其余口径不变。运行 RED。再改 assistantApi（含既有测试连带更新）。
  验收：api 单测全绿。
- [x] T4 AssistantPage 去按钮 + offer 按钮组 + 好/不用：先写组件测试——输入行无「制定计划」按钮；offer 回复下出现［好，做计划］［不用，就聊聊］且 busy 禁用；点好→计划输入态且目标框预填原话、零额外请求；点不用→原话重发带 skip、用户消息不重复、offer 行留历史、按钮消失；选过按钮不再现；既有计划流程测试改经 offer 入口进入。运行 RED。再实现。
  验收：组件测试全绿；视觉不越界（既有 token/字阶/胶囊）；无自动执行。

## C. 类型、回归、收尾

- [x] T5 类型生成 + 契约工件：起后端 gen:api 重生成（两 record 新字段进生成物）；前端 test+build 绿；baseline 升 v12、并行契约升 v1.5、快照重导并 node 校验。
  验收：生成物含新可空字段；四处契约工件口径一致。
- [x] T6 全量回归 + 审查：`mvn -o clean test` 全绿 + 前端 test/build 绿；派 code-reviewer 审查，严重/中等项本变更内 TDD 修完再复审。
  验收：全量数字有输出为证；审查闭环。
  证据：后端 281/281（intent-t6-full.log）、前端 255/255 + build；首轮审查 2 中等：M1（decline 重发失败后重试丢 skip／历史错位）已 TDD 修（retryContextRef 按轮记录上下文；RED=intent-fix-red.log 1 失败、GREEN=intent-fix-green.log 257/257 + build）；M2（T3/T4 的 RED 当时仅终端输出未落盘）**如实登记证据缺口**：T3/T4 红绿循环确已执行（终端可见 6/21 失败）但未留日志文件，不补造历史日志；本修复轮的红绿留痕已归档可查。N1 补 chunk 带 planOffer 被忽略用例；N2 口径随 T7 落 spec。
- [x] T7 文档同步：ai-planning-chat / api-type-alignment delta 落盘变更目录 specs/（以**前一变更合入后**的 spec 为基线）；project.md / AGENTS.md 口径补意图询问。
  验收：文档无矛盾；delta 基线正确。
- [x] T8 真机冒烟：带钥匙——聊天发"帮我制定一份每天阅读的计划"→主动询问→点好→预填→走完计划流程；再发一句闲聊确认不多问；点不用路径确认正常回答。无钥匙——说法命中询问、未命中照常。留截图；冒烟后 DB 恢复种子态、向量文件清理。
  验收：截图存 验收截图/；密钥未入留痕；DB 行数复原。
  证据：带钥匙六步全中（intent-key-01…06：无制定计划按钮→真模型判意图出询问→点好预填→草案/提案/执行《把书读起来》→目标页核对→闲聊不多问→decline 后正常回答且问话留历史、用户消息仅一条）；无钥匙三步全中（intent-nokey-01…03：说法命中秒回询问、decline 走既有模板分支（子代理核对源码确认属预期）、闲聊不出询问）；两轮禁词 0 命中；密钥日志 sk- 明文 0 命中；冒烟后 DB 复原种子态（1 active / 0 打卡 / 0 提醒）、向量四文件已删、临时走查服务与配置已停/删。过程披露：用户首次重启时旧进程未停致新实例端口占用失败，经停旧进程后二次重启成功；带钥匙步骤 5 模型回复提及旧目标已归档属 RAG 内容层选择（既有行为，非本变更引入），结构核对不受影响。
- [x] T9 归档（**待用户验收后才可执行，且须在 add-case-grounded-plan-flow 归档之后**）：合入 specs、移动变更目录至 archive。
  验收：用户明确「已验收、可归档」后执行；先合 specs 后移目录；串行顺序满足。
  证据：用户 2026-12-08 明确「归档吧」；前一变更已于同日先归档，串行满足；两份 delta 合入 openspec/specs/ 后目录移至 archive/2026-12-08-add-plan-intent-offer/。
  后续候选（未实现、不属本变更）：用户真机试问「你用的是什么模型」时模型瞎编「不依赖外部大模型」（参考资料无自我介绍事实）；建议另立小提案补自我介绍事实或 meta 问题固定回答，经用户确认后再做。