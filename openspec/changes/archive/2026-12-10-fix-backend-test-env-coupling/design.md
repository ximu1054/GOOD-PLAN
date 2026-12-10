# Design: fix-backend-test-env-coupling

## 1. 门控是怎么被环境泄漏进来的

三把钥匙都是"只从环境变量读"，装配分支由它决定（这是 `docs/adr/0004` 与基线 1.8 定的，本变更不碰）：

| 钥匙 | 绑定点 | 控制什么 |
| --- | --- | --- |
| `DASHSCOPE_API_KEY` | `assistant/rag/RagConfig`（判据是环境变量本身，不是 `spring.ai.dashscope.api-key`——后者有占位串恒非空） | 事实库 / 案例库 / 回答生成 / 计划草案 / 提案 / 两个意图分类器 / 经验浓缩 共 11 个 bean 是否装配 |
| `BOCHA_API_KEY` | 同一个 `RagConfig`，绑到 `bocha.search.key` | 经验搜索能否真出网 |
| `AMAP_API_KEY` | `amap.weather.key`（`WeatherConfig` 注入 `WeatherService`） | 天气端点是查真天气还是直接不可用 |

泄漏路径有两条，都不是生产代码的问题：

- **`@SpringBootTest` 类**：测试上下文加载真实的 `backend/src/main/resources/application.yml`（仓库里**没有** `backend/src/test/resources/`，已核实），门控表达式 `@ConditionalOnExpression("!'${DASHSCOPE_API_KEY:}'.isEmpty()")`（`RagConfig.java:29`）走 Spring `Environment` 解析占位符，而 `Environment` 包含系统环境变量 → 开发机上设了真钥匙，门控就自己打开了。

  类注解里的 `properties` 优先级高于系统环境变量，**所以写了就能钉住——这一点已被现存用例实测证明**：`AssistantApiTest` 钉的是空值，而本机环境里有真钥匙，该类 11 条断言（含 `experienceQuestionWithoutKeysStreamsShelfCopyWithoutWriting` 这类只能由无钥匙路径成立的断言）今天全绿。即空值确实盖过了环境变量，本变更的机制不需要重新发明。
- **`RagConfigTest` 的 `ApplicationContextRunner`**：runner 默认带 `StandardEnvironment`（含系统环境变量），三条"无钥匙"用例调用的是裸 `runner.run(...)`，没覆盖属性 → 同样被环境打开。它的三条"有钥匙"用例反倒是对的（写了 `withPropertyValues("DASHSCOPE_API_KEY=test-key-not-real")`）。

结论：修法只需要在测试侧把属性说清楚，零生产改动。

附带收益：门控关掉后，那 6 个无钥匙全上下文类不再提前构造 `KnowledgeBaseService` / `CaseLibraryService`——它们的构造函数会读 `backend/data/` 下的向量文件（`RagConfig.java:44-55`）。**但这条收益不覆盖全部全上下文类**：`WeatherApiTest` 只钉天气一把钥匙，在带真钥匙的机器上它仍会装配 11 个 RAG bean 并只读 `./data`（已核：`KnowledgeBaseService.loadPersisted()` 捕获 `RuntimeException`、只读不写，`backend/data/` 下四个文件 mtime 未变，不影响任何断言）；两个钉非空假钥匙的类同理。是否连它们一并钉死，属后续变更决策。

## 2. 现状盘点（逐类）

全上下文类共 9 个（以 2026-12-10 仓库现状核数：`backend/src/test` 下 41 个 java 文件 = 9 个 `@SpringBootTest` 类 + 1 个本变更新增注解 + 9 个 `@WebMvcTest` 切片类 + 22 个纯 Mockito 单测与夹具）。当时只钉了 4 个全上下文类，漏 5 个。

| 测试类 | 意图验证的分支 | 是否钉了 | 今天状态 |
| --- | --- | --- | --- |
| `assistant/AssistantApiTest` | 无钥匙 | ✅ 钉了 | 绿（正确路径） |
| `weather/WeatherApiTest` | 无天气钥匙 | ✅ 钉了 | 绿 |
| `assistant/PlanIntentOfferRagApiTest` | 有钥匙（假钥匙 + mock 模型） | ✅ 钉了非空 | 绿 |
| `assistant/PlanRagDegradationApiTest` | 有钥匙（假钥匙 + mock） | ✅ 钉了非空 | 绿 |
| `assistant/PlanIntentOfferApiTest` | 无钥匙 | ❌ 未钉 | **红 1 条**，且断言读到了本机目标 |
| `assistant/PlanDraftApiTest` | 无钥匙 | ❌ 未钉 | 绿但在错误分支 |
| `assistant/PlanProposalApiTest` | 无钥匙 | ❌ 未钉 | 绿但在错误分支 |
| `ApiDocsTest` | 契约暴露（与钥匙无关，但门控开着会改变 bean 图） | ❌ 未钉 | 绿 |
| `review/ReviewApiTest` | 周报端点约定（同样与钥匙无关，但 bean 图随环境变） | ❌ 未钉 | 绿但多建 11 个无关 bean |
| `assistant/rag/RagConfigTest` | 有钥匙 / 无钥匙两套 | ⚠️ 只有"有钥匙"钉了 | **红 3 条** |
| 其余 30 个文件 | 9 个 `@WebMvcTest` 切片类（mock 服务）+ 21 个纯 Mockito 单测与无测试夹具 | 不涉及 | 绿 |

## 3. 方案取舍

**候选 A：每个测试类自己在注解里写空值**（既有 4 个类的做法）。
优点：读代码时一眼看到这个类跑在哪条分支；对 Spring 行为零假设。缺点：四行字面量要在 5 个类里各抄一遍，改一次扫 5 处——按 `coding-conventions` 的 DRY，重复第三次就必须提炼。

**候选 B：抽一个测试元注解 `@NoVendorKeysSpringBootTest`**（内部声明 `@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {...})`，属性至少四条，见下方「必须一起钉住的陷阱」），无钥匙类统一改用它。✅ **选这个**。

**必须一起钉住的陷阱（已有实测记录，不是推测）**：只写 `DASHSCOPE_API_KEY=` 会把上下文直接钉死——`application.yml:39` 是 `spring.ai.dashscope.api-key: ${DASHSCOPE_API_KEY:sk-not-configured}`，把环境变量占位符盖成空串后，该属性也解析为空，DashScope 自动配置会以「DashScope API key must be set」拒绝启动测试上下文。这个坑 `AssistantApiTest.java:40-46` 已经踩过并用一行占位钥匙填上了，注释里写明是实测结论。因此统一注解的属性必须是一组四件：

```
"DASHSCOPE_API_KEY=",                                              // 关门控（RagConfig 判据）
"spring.ai.dashscope.api-key=not-configured-placeholder",          // 让 starter 仍能构造 bean（永不实际调用）
"BOCHA_API_KEY=",
"AMAP_API_KEY="
```

只钉其中一部分会得到的不是「无钥匙路径」而是「上下文起不来」，比现在更难诊断。

理由：重复的是"同一条语义"（声明本项目不读厂商钥匙），不是形似而异义，符合提炼条件；同语义声明将出现 5 处（`AssistantApiTest` 既有 1 处 + 本变更新增 4 处），已过 `coding-conventions` 的第三次门槛；收敛后单一来源，将来加第四把钥匙只改一处；另外这几类的注解属性值变得完全一致，Spring 测试上下文缓存可以复用同一份上下文，全量跑的时间只会下降。
需要保留自己 `properties` 的类不进这个注解：`PlanIntentOfferRagApiTest` / `PlanRagDegradationApiTest`（钉的是**非空**假钥匙，与上面四件不同义）、`WeatherApiTest`（只钉天气一把，且不指望关掉 RAG 门控）。它们继续内联。
风险与退路：Boot 3.5 的 TestContext 对测试类上的组合注解（meta-annotation）做递归属性合并，这条要**先实测**再铺开（T1 就是干这个的；同时也要实测确认四件属性同时生效）。若不生效，退化为：5 个类保持内联 + 在注解邻近位置注明"四行字面量受注解必须是编译期常量的限制无法集中"，并按规则回到本提案修订——不擅自换方案。

**候选 C：加 `backend/src/test/resources/application.properties` 全局钉默认值**。否。① 同名配置文件与主 `application.yml` 的加载优先级依赖扩展点顺序，是隐性陷阱（本仓库有过可空形态被静默忽略的同类教训——隐式配置不写在代码里就难排查）；② "有钥匙"用例得在同文件里反向覆盖，绕；③ 会把"这个类跑哪条分支"从代码里挪到看不见的地方，正是本次要消灭的性质。

**候选 D：改 `RagConfig` 只读某个 spring property、不读环境变量**。否。违反"密钥只从环境变量来"的红线（AGENTS.md、基线 1.8），且属生产行为改动，不在本变更范围。

**候选 E：在跑测试前用脚本清空环境变量**。否——**这就是现状**，已写在归档变更 `2026-12-10-fix-assistant-thread-autoscroll` 的 T6 证据里。它把确定性放在人的动作上，本变更要把它拿掉。

## 4. spec 增量与验收映射

新建能力 `openspec/specs/backend-test-hermeticity/spec.md`（归档时落盘，正文如下）。

### Requirement: 自动化测试结果不受厂商密钥环境变量影响

后端测试套件 SHALL 只由代码决定结果；开发与 CI 环境**无论是否设置** `DASHSCOPE_API_KEY` / `BOCHA_API_KEY` / `AMAP_API_KEY`，全量测试结果 SHALL 一致且全绿。

- **Scenario 1（带真钥匙跑）**：WHEN 在一个 `DASHSCOPE_API_KEY` 为真实非空值的 shell 里执行 `mvn test`，THEN 输出 `Failures: 0, Errors: 0`，且用例总数与不带钥匙时相同。
- **Scenario 2（不带钥匙跑）**：WHEN 在三个变量均未设置的 shell 里执行同一命令，THEN 同样全绿、总数相同。
- **Scenario 3（不靠手工准备）**：WHEN 按项目默认命令（`cd backend && mvn test`）在开发机或流水线上执行全量测试，THEN **不需要任何环境变量前置动作**（不设、不清空、不注入）；仓库内 SHALL NOT 存在执行 `Remove-Item Env:` / `del Env:` 的构建脚本或流水线配置。为验证 Scenario 2 而**刻意构造**的无钥匙子进程 shell 属验证手段，不在禁止之列，但不得写进任何脚本或流水线（本变更实测用的是一次性内联命令，仓库内零残留）。

### Requirement: 无钥匙分支必须在测试自身声明

任何意图验证"没配密钥 → 走内置模板 / 简版计划 / 端点不可用"的测试，SHALL 在自己的注解或上下文构造里显式声明钥匙为空；SHALL NOT 依赖运行环境的变量恰好未设置。

- **Scenario 4（门控真的关掉）**：WHEN 加载以统一注解启动的全上下文（`ApiDocsTest`），THEN `RagConfig` 这个门控配置类本身不在容器里，且 `KnowledgeBaseService`、`CaseLibraryService`、`PlanDraftGenerator`、`PlanIntentClassifier`、`ExperienceReplyGenerator` 五个 bean 均不存在。该断言全仓库只写一处，不给每个类各抄一份。钉住门控配置类本身是为了让 `RagConfig` 内将来新增的任何 bean 自动落入覆盖（T7 审查建议 3）。
- **Scenario 5（分类器用例不被环境翻转）**：WHEN 跑 `RagConfigTest` 的三条"无钥匙"用例，THEN 上下文里的向量库与生成器 bean 集合为空，且该结论不随外部环境变量变化。
- **Scenario 6（断言未被放宽）**：本变更前后，`mvn test` 的用例总数 SHALL 不减少，既有断言 SHALL 逐条保留（按下方映射表的三重口径为证，不单独依赖 `git diff`）。

| 场景 | 由什么证明 |
| --- | --- |
| 1 / 2 / 3 | 两次全量 `mvn test` 输出留档（`t4-run-with-real-key.log` / `t4-run-no-key.log`，**日志首行各带一行 `PROBE` 环境探针**，只记密钥有无与长度、不记值——否则两份日志除时间戳外无法区分，而这正是本变更要造成的结果）；Scenario 3 额外以"全仓脚本扫描 `del Env:` 零命中"为证 |
| 4 | `ApiDocsTest` 里 T3 新增、T7 加固的那一条集中断言（5 个 RAG bean + `RagConfig` 门控类本身），均有先红后绿证据；各类既有的"退内置简版 / 模板文案"断言在钉死后仍绿，作为间接佐证 | 
| 5 | `RagConfigTest` 三条既有用例本身转绿（它们就是这个命题的测试） |
| 6 | **不能用 `git diff` 单独作证**：`backend/src/test` 下 41 个文件只有 18 个入版库，`assistant/` 与 `weather/` 整目录未跟踪，diff 对它们恒为空（空 diff = 未跟踪，不等于未改动）。实际采用三重口径：① 逐类用例数比对**变更前**的归档日志（`openspec/changes/archive/2026-12-10-fix-assistant-thread-autoscroll/exp-s6-backend.log`，同为 347 条）；② RED 日志里的**失败行号锚点**与当前源文件逐行对齐（如 `PlanIntentOfferApiTest:70` 仍是 `isEqualTo(OFFER)` 精确等值）；③ 断言强度普查（`isEqualTo` 54 / `containsExactly*` 5 / `doesNotContain` 25；`SoftAssertions`、`isInstanceOf`、`isIn(`、`isNotEmpty()`、`@Disabled`、`Assumptions.`、`System.getenv` 均 0 命中）。`git diff` 只覆盖 `ApiDocsTest` / `ReviewApiTest` 两个已跟踪文件。建议归档前把这批未跟踪文件入版库，以后同类审查才有可复现基线 |

## 5. 涉及的模块

- 只读依赖（不改）：`assistant/rag/RagConfig.java`（门控判据）、`weather/WeatherConfig.java`、`assistant/rag/ForbiddenOutputGuard.java`（无钥匙路径的护栏断言来自它）。
- 新增文件 1 个：`backend/src/test/java/com/kuajing/backend/NoVendorKeysSpringBootTest.java`（测试专用注解，不在 `src/main` 下，不进产物）；属性内容见第 3 节候选 B 的四件列表。
- 修改 6 个测试类（5 个改用统一注解 + `RagConfigTest` 补属性）；`AGENTS.md` 本地运行段一处措辞。
- **不新增 Maven 依赖，不新增 profile，不改 `pom.xml` / `application.yml` / `schema.sql` / `data.sql`。**

## 6. 与既有规则的一致性自检

- **YAGNI**：无预留参数、无"将来可能有用的开关"；元注解只暴露 `RANDOM_PORT` 一种形态（6 个无钥匙类全部如此），不做属性转发；`RagConfigTest` 只钉有绑定点的那一把钥匙，不在无人读取的上下文里预钉配置项。
- **DRY**：本变更正是 DRY 的补作业（同语义声明到第 6 次才提炼已属迟到，见候选 B 理由），并显式记录退路。
- **TDD**：本变更的"测试"就是测试套件本身。RED 证据已有——今天 347 条中 4 条红且根因确定为环境；GREEN 证据为钉死后两次全量全绿。不存在"先改实现再补测试"，因为没有实现。
- **`backend.md §6`**：该条要求"测试…不依赖真实数据库"，本变更不涉及数据库；该条"禁止删除、跳过或放宽断言"已列为硬约束（Scenario 6）。
- **`database.md`**：不碰库表与种子，无 `ALTER TABLE` 条目需要列。
- **`api-conventions` / 前端类型链**：零端点、零 DTO 变化，以 `npm run gen:api` 产物零 diff 反证。

## 7. 遗留事实（本变更不解决，明确指向后续）

`PlanIntentOfferApiTest` 的断言之所以能把"每天喝一口水"读进来，是因为该类**没有 mock 仓储、直连开发库 `kuajing`**。本变更把它钉回无钥匙分支后，它仍然直连开发库——只是恰好不再受钥匙影响而已。同时 `backend.md §6` 的"不依赖真实数据库"对现存 9 个 `@SpringBootTest` 类而言是**已违反状态**（本机 `kuajing` 库当前有 3 条目标：2 条归档 + 1 条 active「每天喝一口水」，`check_in` 0 行，与 `data.sql` 的种子态已经漂移）。这两件事的处理方式由用户 2026-12-10 定下：普通检查不连数据库，**取数检查可以例外，允许碰业务库**。因此下一个变更 `add-repository-layer-tests` 不新建测试库，而是直接在现有库上把 7 个查询的语义第一次真跑一遍，并用事务回滚 + 独立 `user_id` + 前后快照比对三条约束证明没有碰脏已有业务数据。本变更不做数据层的事，是为了不让"钉钥匙"这件一小时内能验完的事被它拖住。
