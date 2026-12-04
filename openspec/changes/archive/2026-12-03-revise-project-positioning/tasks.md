# Tasks: revise-project-positioning

> 本变更为纯文档修改，无代码行为变化，各任务不适用 TDD；验收以文档内容核对为准。按依赖顺序执行。

- [x] 1. 修订 `openspec/project.md`
  - 定位改为"「归队」AI 目标打卡助手（项目代号：Good Plan）"，理念"反放弃引擎"；指向产品方案报告为唯一来源，不复制模块清单；
  - 边界与约定按 design.md 取舍 4 重写（单用户 dev-user、无鉴权、断签无损、完成率口径、范围外清单）；
  - 技术栈表三层选型不变，新增 UI 组件库行（shadcn/ui + Tailwind CSS，标注安装随首个前端功能变更引入）。
  - **验收**：全文无"跨境电商""入境旅游"字样残留；定位/边界/技术栈与 proposal.md 的 What Changes 逐条对应；不出现具体功能清单、不预放开 Spring AI 对接。

- [x] 2. 新增 `docs/adr/0002-项目定位转向归队打卡助手.md`
  - 包含：背景（报告 GO/NO-GO 结论与关键数据）、决策（转向「归队」打卡助手，代号 Good Plan）、理由、被否决备选（保留跨境电商定位；入境旅游平台方向；通用型打卡助手——报告判 NO-GO）、影响（技术栈不变、http-server spec 不变）。
  - **验收**：编号 0002 顺延、存放 `docs/adr/`；被否决备选至少含上述三项且各附一句理由；与 project.md 新定位表述一致。

- [x] 3. 新增 `docs/adr/0003-前端UI组件库选型.md`
  - 包含：决策（shadcn/ui + Tailwind CSS，按需引入）、维持 React+Vite 的理由（本地单用户工具无 SEO/SSR 需求）、被否决备选（Next.js / MUI / Ant Design Mobile）及理由、安装后置说明（归 homepage-shell 变更）。
  - **验收**：编号 0003 顺延；明确 ADR-0001 继续有效；三个被否决备选各附一句理由；不含任何已安装依赖的表述（本次零代码改动）。

- [x] 4. 修订 `AGENTS.md`
  - 项目概览与定位描述同步为「归队」打卡助手（代号 Good Plan）；目录地图补充 `docs/归队-AI目标打卡助手-产品方案.md`；技术栈结论、开发流程、本地运行等仍然准确的内容不动。
  - **验收**：全文无"跨境电商""入境旅游"字样残留；概览与 project.md、ADR-0002/0003 表述一致；目录地图各路径职责与实际仓库结构相符。

- [x] 5. 全仓一致性核对
  - 检索 `openspec/`（archive 除外）、`docs/`（报告原文除外）、`AGENTS.md` 中旧定位残留；确认 `frontend/`、`backend/`、`openspec/specs/` 零改动。
  - **验收**：上述范围内无"跨境电商/入境旅游"残留（archive 历史归档、外部报告原文、代码占位文案除外，后者已在 proposal.md Impact 登记）；改动仅限任务 1–4 涉及的四个文档文件。