# 变更归档目录

本目录存放**已完成并固化**的变更提案，是项目的历史记录。

## 归档规则

1. **归档时机**：变更的 tasks.md 全部勾选为 `- [x]`，且验收通过（相关测试全绿、spec 场景均有实现）。未完成的变更不得移入本目录。
2. **先合规格，后移目录**：归档前必须先把该变更的能力增量（新增/修改的 Requirement 与 Scenario）合并进 `openspec/specs/` 对应的 spec.md；新能力则新建 `specs/<capability>/spec.md`。顺序不可颠倒，防止能力增量丢失。
3. **命名规范**：归档目录名为 `<YYYY-MM-DD>-<change-id>`，日期取归档当天，例如 `2026-12-03-bootstrap-project`。
4. **整体移动**：把 `openspec/changes/<change-id>/` 整个目录（proposal.md、design.md、tasks.md 及其他附件）移动进来，不删除、不拆分任何文件。
5. **只读约束**：归档后的目录不再修改。如需推翻已归档的决策，走新的变更提案（必要时新增 ADR），而不是改写历史。

## 如何查阅

- 想知道"系统现在能做什么"：看 `openspec/specs/`。
- 想知道"某个能力当初为什么这样做"：按 change-id 或日期在本目录找到对应变更，读其 proposal.md 与 design.md。