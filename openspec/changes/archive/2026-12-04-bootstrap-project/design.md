# Design: bootstrap-project

## 技术选型

技术栈由用户预先确定（React + TypeScript / Spring Boot 3 + Java 17 / MySQL 8），本设计只在既定栈内做工具级选择，完整候选对比见 `docs/adr/0001-技术栈选型.md`。

| 决策点 | 结论 | 候选与取舍 |
| --- | --- | --- |
| 前端构建工具 | Vite 5 | CRA 已停止维护；Next.js 的 SSR 对纯内部 SPA 是多余能力（YAGNI）。Vite 启动快、配置最少 |
| 前端框架版本 | React 18 + TS 5 | React 19 生态兼容性尚在过渡，18 稳定且资料充分 |
| 后端框架 | Spring Boot 3.5.x | 对比 Node.js（前后端同语言但团队栈已定 Java）与 Quarkus（启动快但生态与熟悉度不足）；Boot 3 是 Java 17 上的主流长期支持线 |
| 后端构建工具 | Maven | 用户指定 pom.xml；Gradle 灵活但对本项目无额外收益 |
| 数据库 | MySQL 8 | 对比 PostgreSQL（功能更强但团队更熟 MySQL）；8.x 的窗口函数/CTE 已够用 |
| ORM | Spring Data JPA | Boot 生态默认选择；当前仅引入依赖与数据源配置，不建任何实体（YAGNI） |

## 架构分层

```
frontend (React SPA, :5173)
    │  /api/** （Vite dev 代理 → :8080）
    ▼
backend (Spring Boot REST, :8080)
    │  Spring Data JPA
    ▼
MySQL 8 (localhost:3306/kuajing)
```

- 前端只通过 `/api/**` JSON 接口访问后端，不直连数据库。
- 后端当前唯一端点 `GET /api/health`（对应 http-server spec），不依赖数据库可用性。
- 数据源配置用环境变量占位（`DB_URL` / `DB_USERNAME` / `DB_PASSWORD`），本地默认值可直接起服务；JPA `ddl-auto: none`，不自动建表。

## 目录结构

```
Q-step1/
├── .qoder/            # Harness：rules / commands / skills / agents
├── openspec/          # 规格库：project.md / specs/ / changes/（含 archive/）
├── frontend/          # React + TS + Vite SPA
├── backend/           # Spring Boot 3 + Maven REST API
├── docs/adr/          # 架构决策记录
└── AGENTS.md          # 项目概览与目录地图
```

## 关键取舍

- **手写最小配置而非脚手架生成**：`npm create vite` / Spring Initializr 会带入 demo 资源与多余文件；手写保证每个文件都有明确用途，符合 YAGNI。
- **健康检查用 @WebMvcTest 切片测试**：不加载数据源，测试不依赖本地 MySQL，可独立重复运行。
- **本次不安装依赖、不启动服务**：交付物是最小可运行配置文件；运行验证由用户在具备 Node/JDK 环境时执行。