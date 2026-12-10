# backend-repository-semantics Specification（变更增量）

> 本增量只含**新增 Scenario**，合入时追加到既有 `openspec/specs/backend-repository-semantics/spec.md` 的 Requirement「实体与库表映射在测试期受校验」之下，**不重复该 Requirement 的正文**。
>
> 来源：`fix-datetime-day-rollover` design §7 第二条（原文照此）。

## Requirements

### Requirement: 实体与库表映射在测试期受校验（增量：只补 Scenario，正文不改）

#### Scenario: 日界时刻的归属由列精度钉住

- **WHEN** 取数用例在当天最后半秒写入一条记录
- **THEN** 读回后的日期归属必须仍是当天，且以「当天」为单位的窗口查询必须命中它
- **AND** 该用例必须用真库执行（`DATETIME(0)` 的四舍五入行为 mock 永远测不到）

## 合入方式（归档时执行）

1. 打开 `openspec/specs/backend-repository-semantics/spec.md`，定位 `### Requirement: 实体与库表映射在测试期受校验`。
2. 把上面那条 `#### Scenario: 日界时刻的归属由列精度钉住`（含三条 WHEN/THEN/AND）**追加**到该 Requirement 现有 Scenario 之后（现有 3 条为「漂移即暴露」「校验的能力边界不得被夸大」「校验对象是本地库的当前状态」）。
3. 不改动该 Requirement 的正文，也不改动其它 Requirement。
4. 该 Scenario 与既有的「校验的能力边界不得被夸大」互补：那条已写明 `validate` **抓不到精度差异**，本条给出精度差异**只能由真库用例回答**的具体落点。
