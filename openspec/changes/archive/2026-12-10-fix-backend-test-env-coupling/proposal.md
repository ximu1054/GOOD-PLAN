# Proposal: fix-backend-test-env-coupling

## Why

后端的自动化测试**结果取决于跑它的那台机器上有没有设 API 密钥**。这不是隐患，是今天已经发生的事实。

2026-12-10 全量跑 `mvn test`：`Tests run: 347, Failures: 4`。四条红全部来自同一个根因——本机环境变量里有一把真的百炼密钥（`DASHSCOPE_API_KEY`，35 字符），而该被钉住门控的全上下文测试类没有把"恒无密钥"这句话钉进自己的配置（仓库里共 9 个全上下文测试类，当时只钉了 4 个）。

```
RagConfigTest.beansAbsentWhenDashScopeKeyIsNotSet
RagConfigTest.caseBeansAbsentWhenDashScopeKeyIsNotSet
RagConfigTest.experienceBeansAbsentWhenDashScopeKeyIsNotSet
PlanIntentOfferApiTest.planPhraseStreamsOfferWithPlanOfferEndFrame
```

最后一条的断言差异最能说明问题：

```
expected: "看起来你想定个计划，要我帮你做一份吗？"
 but was: "每天喝一口水：吃完早饭之后，只做「拿起水杯喝一口」这一小步。"
```

回来的是**开发机本地库里那条真实目标**的文案。也就是说：测试以为自己在验"没配密钥时该走哪条路"，实际走的是"配了密钥时那条路"，还顺手把本机业务数据读进了断言。

比"红"更糟的是"绿错了"。同样的漏钉还出现在 `ApiDocsTest`、`PlanDraftApiTest`、`PlanProposalApiTest`、`ReviewApiTest` 四个类上——它们今天是绿的，但绿在**错误分支**上：前三个本该验证"没密钥 → 退回内置简版计划 / 模板回答"，实际却因为密钥在环境里而进了案例接地的模型路径。这类"通过"没有证明任何东西，而且一旦真的出网，就是在花用户的付费配额。（`ReviewApiTest` 的周报断言本身不碰密钥分支，但它的上下文照样会把 11 个 RAG bean 建起来，结论仍随环境漂移。）

这个坑项目里已经踩过一次：归档变更 `2026-12-09-add-assistant-experience-search` 的审查记录里，把"在测试注解里显式钉死密钥属性"定为修法（`AssistantApiTest`、`WeatherApiTest`、`PlanIntentOfferRagApiTest`、`PlanRagDegradationApiTest` 都照做了）。但当时**没有横向扫一遍全部测试类**，于是 9 个全上下文类里只钉了 4 个、漏了 5 个；并且归档变更 `2026-12-10-fix-assistant-thread-autoscroll` 的 T6 证据里写的是"跑前置空 DASHSCOPE/BOCHA/AMAP 环境变量"——**用手工清环境来代替测试自身的确定性**，等于把这个坑留在原地等着复发。

本变更就是把这条已经定过的修法执行彻底：让 347 条测试的结果只由代码决定，不由环境变量决定。

## What Changes

1. **每个"无密钥"用例自己声明无密钥**。凡是意图验证"没配密钥"路径的测试，必须在自己的注解 / 上下文构造里显式把密钥置空，禁止依赖"运行前恰好没设环境变量"。覆盖范围：
   - `RagConfigTest` 三条 `*AbsentWhenDashScopeKeyIsNotSet` 用例（`ApplicationContextRunner` 显式给空值）；
   - 5 个漏钉的 `@SpringBootTest` 类：`PlanIntentOfferApiTest`、`PlanDraftApiTest`、`PlanProposalApiTest`、`ApiDocsTest`、`ReviewApiTest`。
2. **另外两把钥匙在"有绑定点"的上下文里一并钉**。`AMAP_API_KEY`（天气）、`BOCHA_API_KEY`（经验搜索）与百炼钥匙是同一类问题（同样从环境变量读、同样控制装配分支），在所有读它们的测试上下文里显式声明。**钉哪几把的判据只有一条：该属性在这个上下文里有无绑定点**（不按厂商分档、不按习惯照抄）。全上下文类三把都有绑定点（`WeatherConfig` 无 `@Conditional`，每个全上下文都会注入 `WeatherService`），故全钉；而 `RagConfigTest` 用 `ApplicationContextRunner`、**不加载** `application.yml`，`BOCHA_API_KEY → bocha.search.key` 与 `AMAP_API_KEY → amap.weather.key` 这两条映射都写在 yml 里，在该 runner 内无人读取，故只钉以环境变量名本身为键的 `DASHSCOPE_API_KEY=`（`coding-conventions` YAGNI：不留无人读取的配置项）。
3. **这套声明收敛到一处，不再逐类抄**。"跑测试时本项目不读厂商钥匙"这句话本变更新增 5 个类后会同语义出现 6 次（含 `AssistantApiTest` 已有的一处），已过 `coding-conventions` 里"第三次重复必须提炼"的门槛；本变更把它收成一个测试专用注解，无钥匙类统一改用。钉**非空假钥匙**的两个类（`PlanIntentOfferRagApiTest`、`PlanRagDegradationApiTest`）与只钉天气一把的 `WeatherApiTest` 语义不同，保持各自内联不合并。
4. **禁止用"跑前清空环境变量"作为通过条件**。验收标准改为：同一份代码，在**设了真密钥的 shell** 与**没设密钥的 shell** 里各跑一次全量，两次都必须全绿且**用例总数一致**。归档前的回归不再要求任何手工环境准备动作。
5. **守住断言强度**。本变更只允许"把不确定来源钉死"，**禁止**为了让测试变绿而删除、放宽或替换任何既有断言（`coding-conventions` 与 `backend.md §6` 的硬约束）。若钉死后暴露出真实缺陷，如实记录并回到提案补范围，不在本变更里顺手改业务逻辑。

**明确不做（防范围膨胀）**

- **不动业务代码一行**。Service / Controller / DTO / `application.yml` / `schema.sql` 全部不改。
- **不引入测试库、不做测试数据隔离**。本变更只管密钥门控这一件事。"8 个 `@SpringBootTest` 类连的是开发库 `kuajing`、断言会被本机数据影响"是**下一个**变更（`add-repository-layer-tests`）的范围。
- **不引入覆盖率工具**（jacoco）。那是独立决策，需要单独提案。
- **不把 `@SpringBootTest` 拆成更轻的切片测试**。属重构，无当前需求支撑。

## Impact

**代码**（全部在 `backend/src/test/java/com/kuajing/backend/` 下，共 8 个文件：7 个改动 + 1 个新增）

| 文件 | 改动 |
| --- | --- |
| `assistant/rag/RagConfigTest.java` | 3 条"无密钥"用例显式置空密钥属性（该 runner 不加载 `application.yml`，只 `DASHSCOPE_API_KEY` 有绑定点） |
| `assistant/PlanIntentOfferApiTest.java` | 改用统一注解 |
| `assistant/PlanDraftApiTest.java` | 同上 |
| `assistant/PlanProposalApiTest.java` | 同上 |
| `review/ReviewApiTest.java` | 同上（补齐盘点遗漏的第 9 个全上下文类） |
| `ApiDocsTest.java` | 同上，并承载"门控确实关掉"的那一条集中断言 |
| `assistant/AssistantApiTest.java` | 已有的四行内联声明换成统一注解（行为不变，消除重复） |
| `NoVendorKeysSpringBootTest.java`（新增，测试目录下） | 统一注解：四件属性（三把钥匙置空 + 给 starter 留占位钥匙，否则上下文起不来）只在这里写一次 |

`WeatherApiTest`（只钉天气一把）、`PlanIntentOfferRagApiTest` 与 `PlanRagDegradationApiTest`（钉的是非空假钥匙）语义与本注解不同，保持内联不动，只作对照参考。

**specs**：新建能力 `backend-test-hermeticity`，2 条 Requirement（① 测试结果不受密钥环境变量影响；② 无密钥路径必须显式声明）。WHEN/THEN 场景与验收映射见 design.md 第 4 节。

**共享契约基线**：不动。零新端点、零新 schema、零字段与口径变化，因此 `openspec/shared-contract-baseline.md` 的 1.5 / 1.7 / 1.8 无增量。

**前端与类型链**：零影响。后端接口与 DTO 未变，`npm run gen:api` 产物必须与仓库快照零 diff（列为回归验收项，用来反证契约确实没动）。

**文档**：`AGENTS.md`「本地运行」段现在隐含"跑测试前要自己清环境变量"，改为写明"测试自带密钥门控，无需准备环境变量"。

**破坏性**：无。测试用例总数不减；若钉死后出现新的红，说明测的是真实缺陷，按第 4 条走回提案流程，不在本变更内掩盖。

**风险**：钉死后 `PlanDraftApiTest` / `PlanProposalApiTest` 从"有密钥分支"回到"无密钥分支"，断言可能因此变红——这正是本变更要暴露的东西。届时区分两种情况：断言本就描述无密钥期望行为（则应转绿，说明之前是环境干扰）；断言只描述在有密钥下才成立的结果（则属既有测试写错，回到 proposal 补充范围并经确认后才动）。
