# homepage-nudge-card Specification（变更增量）

> 本增量只含**新增 Scenario**，合入时追加到既有 `openspec/specs/homepage-nudge-card/spec.md` 的 Requirement「干预端点与当天去重」之下，**不重复该 Requirement 的正文**。
>
> 来源：`fix-datetime-day-rollover` design §7 第一条（原文照此）。

## Requirements

### Requirement: 干预端点与当天去重（增量：只补 Scenario，正文不改）

#### Scenario: 当天最后一秒的提醒仍属当天

- **WHEN** 提醒产生时刻落在当天 `23:59:59` 之后但不足一秒
- **THEN** 当天的去重查询与「知道了」关闭都必须命中它
- **AND** 库里读回该记录的日期仍是当天（时间列带微秒精度）

## 合入方式（归档时执行）

1. 打开 `openspec/specs/homepage-nudge-card/spec.md`，定位 `### Requirement: 干预端点与当天去重`。
2. 把上面那条 `#### Scenario: 当天最后一秒的提醒仍属当天`（含三条 WHEN/THEN/AND）**追加**到该 Requirement 现有 Scenario 之后（现有 4 条为「首次命中生成并返回」「当天不重复生成」「当天已关闭本次提醒」「无进行中目标」）。
3. 不改动该 Requirement 的正文，也不改动其它 Requirement。
