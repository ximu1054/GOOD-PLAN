![Good plan · 一个帮你制定计划，完整复盘的打卡助手](docs/readme/cover.webp)

# 归队 · AI 目标打卡助手

> 项目代号 **Good Plan** —— 帮你把「断掉的目标」接回来。

## ✨ 产品简介

**归队**是一款帮你把断掉的目标接回来的 AI 打卡助手。

大多数打卡应用，在用户断签的那一刻就放弃了用户：连续天数清零、漏打标红、推送催命。归队反过来做——**断签前干预，断签后无损归队**。界面上不展示连续天数，漏打不标红也不打叉，断签不清零，补签如实留痕而不是伪装成正常打卡。

首页只回答一个问题：今天完成了吗？目标、锚点、最小动作、两个按钮，再加一张当月完成率卡片，一屏看完。状态不好的那天可以只做最小动作，把「今天没完成」变成「今天完成了一点点」。

低谷期它会提前一天轻推一下（「明天是周六，你通常容易漏——明天只做最小版就好」），而不是事后追责。断签之后不弹红字，只给一条归队横幅：断了不算输，回来接着算。

内置的 AI 助手接的是通义千问。它先翻出你自己的数据（目标、打卡统计、进度、周度小结、归队状态）和项目自带的计划案例，再照着这些事实写回复；你问「别人复盘都怎么做」，它会去搜网友经验帖再浓缩成三四句；你说想养成一个习惯，它会先问你要不要做一份计划，再照着案例写出草案。缺钥匙时全部退回内置文案，功能不中断。

界面克制，浅灰底配深色文字，信息层级清晰，移动端优先，桌面端同样干净。

## 🎬 产品截图

![今日面板](docs/readme/01-today-desktop.png)

**今日面板 · 目标、锚点、两个打卡按钮、低干预提醒、当月完成率一屏看完**

![进度页](docs/readme/02-progress-desktop.png)

**进度页 · 整月热力图如实留痕（8 号格里的白点是补签标记），趋势图按周统计，低谷与回升都看得见**

![目标页](docs/readme/03-goals-desktop.png)

**目标页 · 同时只追一个目标，最小动作与锚点写清楚，归档后可再建**

![复盘页](docs/readme/04-review-desktop.png)

**周度归因小结 · 发生了什么、可能为什么、下周试一个**

![助手对话](docs/readme/05-assistant-desktop.png)

**AI 助手 · 先检索你自己的数据，再照着事实写回复（这句回答里的 6 天、86% 来自真实打卡记录）**

| 今日（手机） | 进度（手机） |
| --- | --- |
| <img src="docs/readme/06-today-mobile.png" width="320"> | <img src="docs/readme/07-progress-mobile.png" width="320"> |

> 截图为演示数据，用于展示界面形态；仓库里没有这些数据。

## 🚀 快速开始

**前置**：JDK 17+、Maven、Node.js 18+、MySQL 8。

**1. 建库**

```sql
CREATE DATABASE kuajing;
```

表结构和种子数据由后端启动时自动执行（`schema.sql` / `data.sql`），不用手动导入。

**2. 后端**

```bash
cd backend
mvn spring-boot:run      # http://localhost:8080/api/health
```

数据库连接默认 `localhost:3306/kuajing`、账号密码 `root` / `root`，可用环境变量
`DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 覆盖。

**3. 前端**

```bash
cd frontend
npm install
npm run dev              # http://localhost:5173
```

## 🔑 三把钥匙（都可选）

全部只从环境变量读取，**绝不写入代码、配置文件或 git**。

| 环境变量 | 用途 | 不配会怎样 |
| --- | --- | --- |
| `DASHSCOPE_API_KEY` | 阿里云百炼：RAG、计划、经验浓缩 | 助手退回内置模板，计划退回内置简版 |
| `BOCHA_API_KEY` | 博查 Web Search：搜网友经验帖 | 经验提问退回内置书架文案，零出网 |
| `AMAP_API_KEY` | 高德：品牌栏天气 | 天气端点 503，前端静默不显示 |

后两把依赖第一把——只有 `DASHSCOPE_API_KEY` 存在时，RAG 相关组件才会装配。

## 🧱 技术栈

| 层 | 选型 |
| --- | --- |
| 前端 | React 18 + TypeScript 5 + Vite 5，shadcn/ui + Tailwind CSS 4（开发端口 5173） |
| 后端 | Spring Boot 3.5（Java 17）+ Maven（端口 8080） |
| AI | Spring AI Alibaba（阿里云百炼：`qwen-plus` 对话 + `text-embedding-v3` 向量） |
| 数据库 | MySQL 8 |
| 接口文档 | springdoc（OpenAPI 3.1），前端类型由后端自动生成 |

技术选型理由见 [docs/adr/](docs/adr/)。

## 🧠 助手是怎么「接地」的

三条互相独立的路径，都走通义千问（`qwen-plus`）：

1. **RAG（检索增强）**——把用户自己的数据与项目自带的计划案例向量化，提问时先检索最相关的几条，再让模型照着这些事实写回复。
2. **经验搜索**——只有问「别人复盘都怎么做」这类话才触发：博查 Web Search 取 5 条网页摘要 → 模型浓缩成 3–4 句、200 字以内。有护栏：浓缩文本出现「漏 / 连续 / 坚持 / 加油 / 失败」或任何连续天数即整段丢弃，退回内置文案，且**不声称自己搜过网**。
3. **计划流程**——从案例库取 top3、从事实库取 top2，让模型写出计划草案；用户确认后再转成结构化字段落库。

三条路都有降级：缺钥匙 / 出网失败 / 护栏拦截时退回内置模板，功能不中断。

## 📁 目录结构

```
frontend/   React SPA，/api 开发代理指向后端 :8080
backend/    Spring Boot REST API
docs/       产品方案、交互规格、ADR、验收截图
openspec/   规格驱动工作流的全部产物
  specs/      已固化的能力规格（Requirement + WHEN/THEN Scenario）
  changes/    进行中的变更三件套；archive/ 为已完成变更的只读归档
.qoder/     AI 协作规范：rules / agents / commands / skills
```

## 🧪 测试

```bash
cd backend && mvn test        # 需本地 MySQL 在跑
cd frontend && npm test
```

后端测试**恒定离线、零 token**：需要无钥匙上下文的测试类把厂商钥匙钉为空值，
需要「有钥匙分支」的测试类钉的是假钥匙，都不会真的出网。

## 📐 开发流程：规格驱动

任何功能改动都要先走完整流程，顺序不可颠倒：

1. 在 `openspec/changes/<change-id>/` 写 **proposal.md**（为什么改 / 改什么 / 影响）
2. 写 **design.md**（怎么做 / 关键取舍）
3. 写 **tasks.md**（带勾选框的分步任务，每条一次 TDD 循环）
4. **三件套经确认后**才允许写第一行实现代码
5. 按 tasks 逐条 TDD：RED → GREEN → REFACTOR
6. 验收通过后合入 `openspec/specs/`，变更目录移入 `openspec/changes/archive/`

跨变更的字段、端点与统计口径以上位法
[openspec/shared-contract-baseline.md](openspec/shared-contract-baseline.md) 为准。

## 📄 文档

- [产品方案（调研 + 大纲 + MVP Spec）](docs/归队-AI目标打卡助手-产品方案.md)
- [架构决策记录](docs/adr/)
- [项目级规格](openspec/project.md)
- [AI 协作入口](AGENTS.md)
- 更多界面截图：[docs/验收截图/](docs/验收截图/)
