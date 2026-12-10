# homepage-checkin-action Specification（变更增量）

> 本增量只含**新增 Scenario**，合入时追加到既有 `openspec/specs/homepage-checkin-action/spec.md` 的 Requirement「同日重复覆盖」之下，**不重复该 Requirement 的正文**。
>
> 来源：`fix-checkin-same-day-uniqueness` design §6 第一条（原文照此）。

## Requirements

### Requirement: 同日重复覆盖（增量：只补 Scenario，正文不改）

#### Scenario: 并发重复打卡不产生第二行

- **WHEN** 两个打卡请求针对同一天几乎同时到达
- **THEN** 数据库中该目标该天最多一条 `check_in` 记录
- **AND** 第二次写入 SHALL 被数据层唯一约束拒绝而不是静默新增行

#### Scenario: 重复提交对调用方表现为幂等

- **WHEN** 打卡写入撞上同日唯一约束冲突
- **THEN** 接口仍返回正常打卡视图
- **AND** 该天的记录被本次请求的降级标记与记录时间覆盖

## 合入方式（归档时执行）

1. 打开 `openspec/specs/homepage-checkin-action/spec.md`，定位 `### Requirement: 同日重复覆盖`。
2. 把上面两条 Scenario（各含三条 WHEN/THEN/AND）**追加**到该 Requirement 现有 Scenario 之后（现有 1 条为「当日已有记录再次打卡」）。
3. 不改动该 Requirement 的正文，也不改动其它 Requirement。
4. 第二条 Scenario（幂等）仅在采纳 design §4 **方案②** 时写入；本变更已采纳方案②（用户 2026-12-10 拍板），故两条都写。
