# backend-test-hermeticity Specification（增量）

本文件是变更 `add-repository-layer-tests` 对既有能力 `backend-test-hermeticity` 的**只增不改**增量：新增 1 个 Scenario，既有 2 条 Requirement 与 9 个 Scenario 正文一字不改。

新增原因：本能力的 Purpose 声称「测试结果只由代码决定」，而配套变更引入了**直连本机业务库**的取数语义测试——其结果依赖本机 MySQL 版本（8.4.9 的 `DATETIME(0)` round-half-up）、JVM 时区与本地库既有结构。若不显式写明这是一条**受边界约束的例外**，两份规格会互相否定。因此取数语义的正面要求另立新能力 `backend-repository-semantics`，本能力只登记例外与其边界指向。

## Requirements

### Requirement: 自动化测试结果不受厂商密钥环境变量影响

（既有正文不变，仅新增下列 Scenario。）

#### Scenario: 取数语义测试是受边界约束的例外

- **WHEN** 某类测试的目的是验证数据库查询语义或实体与库表的映射
- **THEN** 它**可以**直连本机业务库（用户 2026-12-10 拍板），此时其结果依赖本机数据库版本与时区，属本能力「只由代码决定」的**明示例外**
- **AND** 该例外 SHALL 受 `backend-repository-semantics` 与 `.qoder/rules/backend.md §6` 的边界约束：事务内造数并回滚、不改动既有业务行、不依赖既有行内容、造数用测试专用 `user_id`
- **AND** 例外**只适用于取数语义测试**；Service 与 Controller 测试仍 SHALL NOT 依赖真实数据库
- **AND** 厂商密钥门控的要求对本例外同样适用——取数测试类 SHALL 使用同一个 `@NoVendorKeysSpringBootTest`，不因连库而放开密钥声明
