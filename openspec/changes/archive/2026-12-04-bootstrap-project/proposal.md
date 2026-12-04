# Proposal: bootstrap-project

## Why

仓库当前为空。在写任何业务功能之前，必须先建立统一的工程基座与 AI 协作规范，否则后续每个变更都会重复讨论技术栈、目录结构与流程，且无法执行 spec 驱动开发（没有 openspec 目录可放提案）。

本次变更一次性完成初始化，为后续所有功能变更提供落点。

## What Changes

- 新建 Harness（`.qoder/`）：两条始终生效的规则（编码三硬规则、spec 驱动流程）、四个 `/opsx:*` 斜杠命令、两个 skill（brainstorming、test-driven-development）、一个 code-reviewer 审查 agent。
- 新建 OpenSpec（`openspec/`）：project.md 项目规格、http-server 已固化能力示例规格、本变更三件套、archive 归档目录及规则说明。
- 新建根文档：AGENTS.md（项目概览与目录地图）、docs/adr/0001-技术栈选型.md（技术栈决策记录）。
- 新建 `frontend/`：React 18 + TypeScript + Vite 最小可运行配置（package.json、tsconfig、vite.config、入口页面）。
- 新建 `backend/`：Spring Boot 3（Java 17）+ Maven 骨架（pom.xml、启动类、`GET /api/health` 健康检查及其测试、MySQL 8 数据源占位配置）。

## Impact

- 全部为新增目录与文件，无存量代码，无破坏性变更。
- 新增已固化能力规格：`openspec/specs/http-server/spec.md`。
- 技术栈自此固定为 React + TS / Spring Boot 3 / MySQL 8，后续变更不得重开选型讨论（如需更换须新 ADR）。