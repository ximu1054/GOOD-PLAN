# Design: add-api-type-codegen

## 方案总述

最小工具链闭环：springdoc 暴露 OpenAPI JSON → openapi-typescript 生成 d.ts → 业务代码以 `components['schemas'][*]` 别名引用。后端暴露与 nullable 语义由一个先失败的全上下文测试驱动（RED→GREEN）；前端类型替换属**重构性质**（无新行为），在既有 36 用例 + tsc 构建保护下进行。

## 1. 后端：springdoc 暴露

- 依赖 `org.springdoc:springdoc-openapi-starter-webmvc-api:2.8.17`（Boot 3.5 兼容线；**api starter 不含 swagger-ui**）。
- 配置锁定 `springdoc.api-docs.version: openapi_3_1`（2.8.x 默认即 3.1，显式锁定防漂移）。
- **nullable 实证结论（apply 期间踩坑记录）**：
  1. 2.8.9 + 3.1：`@Schema(nullable=true)` 在 record 组件上对 string 有效、对 $ref 产出 `{type:"null",$ref}` 混合形态，openapi-typescript 7.13 忽略→丢 null（issue #2840 同族）；
  2. 3.0 模式：string nullable 有效，但 $ref 并列 nullable 被 OpenAPI 3.0 规范忽略，无法表达可空对象；
  3. jakarta `@Nullable`：污染被引用类型本身（GoalView 整体变 type:null），否决；
  4. `resolve-schema-properties: true` 与类型级 `@Schema(nullable=true)`：均无效，否决；
  5. record 无 required 列表→生成类型全可选，须 `requiredMode = REQUIRED` 逐组件声明。
- **最终方案**：组件级 `@Schema(nullable=true, requiredMode=REQUIRED)`（可空字段）/ `requiredMode=REQUIRED`（非空字段）+ **通用 OpenApiCustomiser Bean**（`OpenApiNullabilityConfig`）：遍历 components.schemas 所有属性，凡 `$ref != null` 且带 null 语义（types 含 null 或 nullable=true）者，替换为 `anyOf[{$ref}, {type:"null"}]`；不硬编码 DTO 名，未来新可空对象字段自动受益。openapi-typescript 对 anyOf+null 成员正确生成 `| null`。
- 驱动测试 `ApiDocsTest`：全上下文 RANDOM_PORT；断言 paths 三端点、goal 与 anchor 的 **null 语义**（兼容 nullable=true / type 含 null / anyOf/allOf 包裹，属性本身或其引用 schema 上均可）、required 列表含 goal/today。RED 阶段依赖未加→404 断言失败。

## 2. 前端：生成与引用

- devDependency `openapi-typescript@^7`；script：`"gen:api": "openapi-typescript http://localhost:8080/v3/api-docs -o src/lib/api-schema.d.ts"`。
- **生成物提交进仓库**：日常 `npm test` / `npm run build` 不要求后端在线；仅重新生成时需要后端运行（脚本旁注释 + AGENTS.md 写明）。
- `todayApi.ts` 替换：
  ```ts
  import type { components } from './api-schema'
  export type TodayData = components['schemas']['TodayResponse']
  type TodayView = components['schemas']['TodayView']
  ```
  导出名 `TodayData` 保留 → TodayFocus / 测试文件零改动；`checkIn` 返回 `Promise<TodayView>`。
- 语义等价核对（任务内逐字段）：goal `{title: string; anchor: string | null} | null`、today `{checkedIn: boolean; downgraded: boolean}`，与现手写接口一致；tsc 构建作为类型对齐的最终证据。

## 3. 关键取舍

- **api starter vs ui starter**：选 api（只要 JSON，不要 UI）——YAGNI。
- **生成物提交 vs 每次 build 生成**：选提交——build 不依赖后端在线，CI/新成员克隆即可构建；漂移靠流程（同变更 gen）而非 build 钩子约束。
- **别名保留导出名 vs 全仓改引用**：选别名——组件与 36 用例零改动，变更面最小。
- **nullable 用 @Schema vs jakarta @Nullable**：选 @Schema 显式声明——语义进 OpenAPI 文档本身，不依赖 springdoc 对注解的隐式识别。
- **TDD 边界**：新行为（api-docs 暴露 + nullable）走 RED→GREEN；类型别名替换无新行为，属 REFACTOR，保护网 = 36 前端用例 + 17 后端用例 + tsc。不写 expectTypeOf 类型测试（需 vitest typecheck 模式，超出本变更必要面）。
- **不做漂移自动检查/CI**：流程约束写入 AGENTS.md 即可，工具预留违反 YAGNI。

## 4. 涉及模块

backend：pom.xml、today/TodayResponse.java（注解）、新增 ApiDocsTest；frontend：package.json、lib/api-schema.d.ts（生成）、lib/todayApi.ts；文档：AGENTS.md。运行验证需重启后端（taskkill 旧进程 + mvn spring-boot:run，沿用 wrapper 缓存路径）。