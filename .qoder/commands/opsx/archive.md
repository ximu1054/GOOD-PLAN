# /opsx:archive —— 归档变更并更新 specs

执行本命令时，AI 把一个已完成的变更固化进规格库并归档，使 `openspec/changes/` 只保留进行中的变更。

## 执行步骤

1. 定位变更目录（用户未指定时列出候选让用户选择），检查 tasks.md：**所有条目必须为 `- [x]`**；有未完成条目则拒绝归档并如实报告。
2. 阅读该变更的 proposal.md 与 design.md，提取能力增量（新增/修改的需求与验收场景）。
3. 更新 `openspec/specs/`：
   - 已有能力：把变更中的需求增量合并进对应 `specs/<capability>/spec.md`，保持 `### Requirement:` + `#### Scenario:`（WHEN/THEN）格式；
   - 新能力：新建 `specs/<capability>/spec.md`；
   - 合并后通读一遍，确保规格描述的是"系统现在的行为"，不残留"将要/计划"措辞。
4. 将变更目录整体移动到 `openspec/changes/archive/<YYYY-MM-DD>-<change-id>/`（日期为归档当天）。
5. 向用户报告：更新了哪些 spec 文件、归档到了哪个路径。

## 约束

- 归档目录是历史记录，移入后不再修改其中内容。
- 先合入 specs、后移动目录，顺序不可颠倒（防止能力增量丢失）。
- 不删除变更目录中的任何文件；归档是移动，不是清理。
- tasks 未全部完成时绝不归档；用户坚持则提示先完成或明确废弃该变更。