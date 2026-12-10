# backend-test-hermeticity Specification

## Purpose

后端自动化测试的自足性能力：测试结果只由代码决定，不由运行机器上的厂商密钥环境变量决定；意图验证「没配密钥」路径的测试在自己身上声明这一前提，而不是依赖环境恰好没设。本能力不描述任何产品行为，只约束测试套件的可复现性，防止「本机绿、他机红」与「绿在错误分支上」两类失效。

背景：`DASHSCOPE_API_KEY` / `BOCHA_API_KEY` / `AMAP_API_KEY` 三把钥匙按红线只从环境变量读取，装配分支由它们决定（见 `docs/adr/0004`、`shared-contract-baseline.md` 1.8）。测试上下文加载的是真实的 `backend/src/main/resources/application.yml`，占位符由 Spring `Environment` 解析，而 `Environment` 含系统环境变量——开发机上一旦设了真钥匙，门控就被环境打开，测试结论随机器漂移，还可能真出网烧掉付费配额。

## Requirements

### Requirement: 自动化测试结果不受厂商密钥环境变量影响

后端测试套件 SHALL 只由代码决定结果；开发与 CI 环境**无论是否设置** `DASHSCOPE_API_KEY` / `BOCHA_API_KEY` / `AMAP_API_KEY`，全量测试结果 SHALL 一致且全绿。

#### Scenario: 带真钥匙跑全量

- **WHEN** 在一个 `DASHSCOPE_API_KEY` 为真实非空值的 shell 里执行 `mvn test`
- **THEN** 输出 `Failures: 0, Errors: 0`
- **AND** 用例总数与不带钥匙时相同

#### Scenario: 不带钥匙跑全量

- **WHEN** 在三个变量均未设置的 shell 里执行同一命令
- **THEN** 同样全绿、用例总数相同
- **AND** 两份运行日志各自带一行环境探针（只记录密钥有无与长度，SHALL NOT 记录密钥值本身），使「这次跑在哪种环境下」可事后复核

#### Scenario: 不靠手工环境准备

- **WHEN** 按项目默认命令（`cd backend && mvn test`）在开发机或流水线上执行全量测试
- **THEN** 不需要任何环境变量前置动作（不设、不清空、不注入）
- **AND** 仓库内不存在执行 `Remove-Item Env:` / `del Env:` 的构建脚本或流水线配置

为验证「不带钥匙跑全量」而刻意构造的无钥匙子进程 shell 属验证手段，不在上述禁止之列，但 SHALL NOT 写进任何脚本或流水线配置。

#### Scenario: 取数语义测试是受边界约束的例外

- **WHEN** 某类测试的目的是验证数据库查询语义或实体与库表的映射
- **THEN** 它**可以**直连本机业务库（用户 2026-12-10 拍板），此时其结果依赖本机数据库版本与时区，属本能力「只由代码决定」的**明示例外**
- **AND** 该例外 SHALL 受 `backend-repository-semantics` 与 `.qoder/rules/backend.md §6` 的边界约束：事务内造数并回滚、不改动既有业务行、不依赖既有行内容、造数用测试专用 `user_id`
- **AND** 例外**只适用于取数语义测试**；Service 与 Controller 测试仍 SHALL NOT 依赖真实数据库
- **AND** 厂商密钥门控的要求对本例外同样适用——取数测试类 SHALL 使用同一个 `@NoVendorKeysSpringBootTest`，不因连库而放开密钥声明

### Requirement: 无钥匙分支必须在测试自身声明

任何意图验证「没配密钥 → 走内置模板 / 简版计划 / 端点不可用」的测试，SHALL 在自己的注解或上下文构造里显式声明钥匙为空；SHALL NOT 依赖运行环境的变量恰好未设置。声明方式按上下文形态分两类：全上下文测试类用统一的测试专用组合注解 `@NoVendorKeysSpringBootTest`，轻量 `ApplicationContextRunner` 用例在 runner 属性里声明。

#### Scenario: 门控真的关掉

- **WHEN** 加载以统一注解启动的全上下文
- **THEN** `RagConfig` 这个门控配置类本身不在容器里
- **AND** `KnowledgeBaseService`、`CaseLibraryService`、`PlanDraftGenerator`、`PlanIntentClassifier`、`ExperienceReplyGenerator` 均不存在
- **AND** 该断言在全仓库只写一处，不给每个无钥匙类各抄一份

钉住门控配置类本身是为了让 `RagConfig` 内将来新增的任何 bean 自动落入覆盖，而不必逐个追加类名。

#### Scenario: 统一注解的四件属性缺一不可

- **WHEN** 声明「本上下文无厂商钥匙」
- **THEN** SHALL 同时钉 `DASHSCOPE_API_KEY=`（关门控）、`spring.ai.dashscope.api-key=not-configured-placeholder`（让 starter 仍能构造 bean）、`BOCHA_API_KEY=`、`AMAP_API_KEY=`
- **AND** 缺第二件时上下文以「DashScope API key must be set」拒绝启动，得到的不是无钥匙路径而是启动失败

#### Scenario: 分类器用例不被环境翻转

- **WHEN** 跑 `RagConfigTest` 的三条「无钥匙」用例
- **THEN** 上下文里的向量库与生成器 bean 集合为空
- **AND** 该结论不随外部环境变量变化
- **AND** 同一类的三条「有钥匙」用例仍同时成立（证明属性覆盖生效，而不是把两边都关掉）

#### Scenario: 有钥匙类保持各自内联声明

- **WHEN** 测试意图验证的是「有钥匙」分支
- **THEN** 该类 SHALL 显式钉入非空假钥匙与隔离的向量文件路径，SHALL NOT 改用无钥匙统一注解
- **AND** 只钉单一厂商钥匙的类（如天气）SHALL 保持自己的内联声明

#### Scenario: 钉哪些钥匙以「本上下文有无绑定点」为判据

- **WHEN** 决定一个测试上下文需要显式钉哪几把钥匙
- **THEN** 判据是该属性在**这个上下文**里有无绑定点，而不是按厂商分档或按习惯照抄
- **AND** 全上下文类三把钥匙都有绑定点（`WeatherConfig` 无 `@Conditional`，每个全上下文都会注入 `WeatherService`）故全钉；不加载 `application.yml` 的 runner 只钉以环境变量名本身为键的那把
- **AND** 不因「将来可能用得上」而在无绑定点的上下文里预钉配置项

#### Scenario: 断言未被放宽

- **WHEN** 为消除环境耦合而修改测试
- **THEN** 用例总数 SHALL NOT 减少，既有断言 SHALL 逐条保留
- **AND** SHALL NOT 出现 `@Disabled`、跳过、假设跳过或读取 `System.getenv` 等规避手段

由于本仓库部分测试目录未入版库，`git diff` 对未跟踪文件恒为空——空 diff 表示「未跟踪」而非「未改动」，SHALL NOT 单独作为「断言未被放宽」的证据；须辅以逐类用例数比对变更前基线、RED 日志的失败行号锚点、断言强度普查三重口径。

#### Scenario: 上下文缓存共享是隐式耦合

- **WHEN** 两个测试类的注解属性与 `@MockitoBean` 集合完全相同
- **THEN** 它们共享同一个 Spring 测试上下文缓存（本能力的统一注解让 6 个无钥匙类属性一致，实测全上下文启动数由 7 降为 6）
- **AND** 共享上下文内 SHALL NOT 依赖跨类的桩，也 SHALL NOT 对这些类开启并行执行
- **AND** 给其中任一类增删 mock 会静默拆分或合并上下文，只影响耗时与启动数、不影响正确性
