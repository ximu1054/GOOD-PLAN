# backend-repository-semantics Specification（变更增量）

> 本增量只含**新增 Scenario**，合入时追加到既有 `openspec/specs/backend-repository-semantics/spec.md` 的 Requirement「数据访问语义有真库用例保护」之下，**不重复该 Requirement 的正文**。
>
> 来源：`fix-checkin-same-day-uniqueness` design §6 第二条（原文照此）。

## Requirements

### Requirement: 数据访问语义有真库用例保护（增量：只补 Scenario，正文不改）

#### Scenario: 同日单行由唯一约束保证且只能由真库用例证明

- **WHEN** 用例尝试为同一 `goal_id + actual_date` 写入第二行
- **THEN** 数据库必须以唯一约束冲突拒绝
- **AND** 该断言 SHALL 在真库上执行（测试期的库表映射校验不校验索引与唯一约束，无法替代）

## 合入方式（归档时执行）

1. 打开 `openspec/specs/backend-repository-semantics/spec.md`，定位 `### Requirement: 数据访问语义有真库用例保护`。
2. 把上面那条 `#### Scenario: 同日单行由唯一约束保证且只能由真库用例证明`（含三条 WHEN/THEN/AND）**追加**到该 Requirement 现有 Scenario 之后（现有 7 条为「查询语义被真跑」「区间查询含两端」「排序键被钉死」「跨目标与跨用户不串味」「不改动既有业务数据」「用例能证伪」「观测型用例不固化缺陷」）。
3. 不改动该 Requirement 的正文，也不改动其它 Requirement。
4. 本条与同文件里「校验的能力边界不得被夸大」那条互补：那条已写明 `validate` **抓不到索引与唯一约束**，本条给出「是否存在唯一约束」**只能由真库用例回答**的具体落点。
