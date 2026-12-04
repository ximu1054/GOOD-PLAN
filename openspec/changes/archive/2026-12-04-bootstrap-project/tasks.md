# Tasks: bootstrap-project

每条任务附验收标准；完成并验证后勾选。

## 1. Harness（.qoder/）

- [x] 1.1 写 `rules/coding-conventions.md`：YAGNI / DRY / TDD 三条硬规则，各含具体行为要求。验收：文件非空，三条规则均有可执行的行为描述，frontmatter 为 always_on。
- [x] 1.2 写 `rules/spec-driven-workflow.md`：不可跳步的 spec 驱动流程与禁止行为。验收：文件非空，明确"先三件套后代码"的顺序。
- [x] 1.3 写 `commands/opsx/` 四个命令（explore / propose / apply / archive）。验收：每个文件写清 AI 执行步骤与约束。
- [x] 1.4 写 `skills/brainstorming/SKILL.md` 与 `skills/test-driven-development/SKILL.md`。验收：均含 name/description frontmatter、工作流步骤、约束、验证方式。
- [x] 1.5 写 `agents/code-reviewer.md`。验收：含审查范围、检查清单、输出格式。

## 2. OpenSpec（openspec/）

- [x] 2.1 写 `project.md`：项目定位、技术栈、边界、约定。验收：文件非空且与既定技术栈一致。
- [x] 2.2 写 `specs/http-server/spec.md`：启动端口 / 健康检查 / 404 三条需求。验收：每条 Requirement 至少一个 WHEN/THEN Scenario。
- [x] 2.3 写本变更三件套 proposal.md / design.md / tasks.md。验收：三个文件均非空，proposal 含 Why/What Changes/Impact。
- [x] 2.4 建 `changes/archive/` 并写 README.md 归档规则。验收：README 说明归档时机、命名、specs 同步与只读约束。

## 3. 根目录与文档

- [x] 3.1 写 `AGENTS.md`：概览、技术栈结论、目录地图、ADR 指引。验收：含指向 docs/adr/0001-技术栈选型.md 的说明。
- [x] 3.2 写 `docs/adr/0001-技术栈选型.md`。验收：含状态/背景/候选方案/决策/理由/代价/影响七要素。

## 4. frontend（React + TS）

- [x] 4.1 写 `package.json`、`tsconfig.json`、`tsconfig.node.json`、`vite.config.ts`。验收：scripts 含 dev/build/preview，vite 配置含 /api → :8080 代理。
- [x] 4.2 写 `index.html`、`src/main.tsx`、`src/App.tsx`、`src/vite-env.d.ts`、`.gitignore`。验收：入口链完整（index.html → main.tsx → App.tsx），`npm install && npm run dev` 可启动。
  - 归档当日补验证（2026-12-04）：五文件均在位（index.html 309B、main.tsx 240B、App.tsx 2343B、vite-env.d.ts 37B、.gitignore 38B）；`npm run build` → `✓ built in 1.05s`；dev server `GET /` → 200。

## 5. backend（Spring Boot 3）

- [x] 5.1 写 `pom.xml`：Boot 3 parent、Java 17、web/data-jpa/mysql/test 依赖。验收：XML 结构完整可被 Maven 解析。
- [x] 5.2 先写 `HealthControllerTest`（RED：控制器尚不存在时测试失败），再写 `BackendApplication` 与 `HealthController`（GREEN）。验收：`mvn test` 通过，GET /api/health 返回 200 + {"status":"UP"}。
  - 归档当日补验证（2026-12-04）：`mvn -B test` → `Tests run: 95, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`；`GET /api/health` → `{"status":"UP"}` 200、`Content-Type: application/json`；`GET /api/not-exist` → 404。
- [x] 5.3 写 `application.yml`（8080 端口、MySQL 数据源环境变量占位、ddl-auto: none）与 `.gitignore`。验收：配置含 DB_URL/DB_USERNAME/DB_PASSWORD 覆盖点。

## 6. 验证

- [x] 6.1 递归检查全部 .md 文件非空且含实际文字。验收：输出文件清单与字节数，无一为 0。
- [x] 6.2 输出创建/修改文件清单。验收：清单覆盖上述全部文件。