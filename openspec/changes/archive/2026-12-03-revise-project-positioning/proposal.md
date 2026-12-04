# Proposal: revise-project-positioning

## Why

用户已确认本仓库转向 **「归队」AI 目标打卡助手（项目代号：Good Plan）**，产品方案与调研依据为外部报告 `docs/归队-AI目标打卡助手-产品方案.md`（结论：通用打卡工具 NO-GO，收敛为"反放弃引擎"单点则有条件 GO）。

当前 `openspec/project.md` 与 `AGENTS.md` 仍写"跨境电商平台"，与实际产品方向不一致；规格文档是后续所有变更提案的依据，必须先修正。同时用户已拍板两项前端决策，需落为正式记录：

1. **维持 React 18 + TypeScript + Vite**（否决报告中的 Next.js 提议）；
2. **UI 组件库选用 shadcn/ui + Tailwind CSS**，按需引入。

仓库现状支持零成本转向：仅有健康检查骨架与前端占位页，无任何业务代码。

## What Changes

- 修订 `openspec/project.md`：
  - 定位改为"「归队」AI 目标打卡助手（项目代号：Good Plan）"，核心理念"反放弃引擎：断签前干预、断签后无损归队"；
  - 产品方案以 `docs/归队-AI目标打卡助手-产品方案.md` 为唯一来源，project.md 不复制模块清单；
  - 边界与约定重写：本地单用户 `dev-user`、无登录鉴权、断签无损原则；范围外沿用报告"明确不做"清单（支付、连胜排行榜、多设备同步、社交广场、AI 自由聊天、ML 模型训练等）；
  - 技术栈表保持 React/Spring Boot/MySQL 不变，新增 UI 组件库行（shadcn/ui + Tailwind CSS，标注"依赖安装随首个前端功能变更引入"）。
- 新增 `docs/adr/0002-项目定位转向归队打卡助手.md`：记录转向决策、报告依据、被否决备选。
- 新增 `docs/adr/0003-前端UI组件库选型.md`：记录 shadcn/ui + Tailwind 决策、维持 React+Vite 的理由、被否决备选（Next.js、MUI、Ant Design Mobile）。
- 修订 `AGENTS.md`：项目概览同步为新定位；目录地图补充 docs 下的产品方案报告；仍然准确的内容不动。
- **不改任何代码**：shadcn/ui/Tailwind 的依赖安装与配置属代码改动，归入后续 `homepage-shell` 变更；前端占位页"跨境电商平台"字样同留待该变更替换。

## Impact

- 影响文档：`openspec/project.md`、`AGENTS.md`、新增 ADR-0002 / ADR-0003。
- 不影响 specs：`openspec/specs/http-server/spec.md` 服务基座能力与定位无关，保持不变。
- 不影响代码：`frontend/`、`backend/` 零改动。已知遗留：`frontend/src/App.tsx` 占位文案仍为"跨境电商平台"，由首个前端功能变更修正。
- 报告中的 Spring AI 属后端新增依赖，**本次不引入**，待目标拆解/归因话术功能提案时单独决策（须含降级方案）。
- 无破坏性变更；纯文档修改，无行为变化，任务不涉及 TDD。
- 后续落点：首页 8 个 Spec 单元（specs/homepage-*.md）逐个以独立变更提案引入，首个为 homepage-shell（含 UI 基座安装）。