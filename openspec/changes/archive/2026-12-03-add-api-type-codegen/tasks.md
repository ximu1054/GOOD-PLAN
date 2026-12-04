# Tasks: add-api-type-codegen

- [x] 1. **RED OpenAPI 暴露契约**：新增 `ApiDocsTest`（@SpringBootTest RANDOM_PORT + TestRestTemplate）：GET /v3/api-docs 断言 200、paths 含 /api/home/today 与 /api/home/check-in、TodayResponse.goal.nullable=true、GoalView.anchor.nullable=true。运行 mvn test：新用例失败（404/缺 schema，断言失败），既有 17 用例保持绿。
- [x] 2. **GREEN 暴露与 nullable**：pom 加 springdoc-openapi-starter-webmvc-api:2.8.17；application.yml 锁定 openapi_3_1；TodayResponse 组件级 nullable+requiredMode 注解；新增通用 OpenApiNullabilityConfig（$ref 带 null 语义→anyOf[$ref,{type:null}]）。运行 mvn test：17+新用例全绿（null 语义断言兼容多种合法序列化形态）。
- [x] 3. **运行验证 api-docs**：taskkill 旧后端进程 → mvn spring-boot:run 重启；curl /v3/api-docs 输出到文件核对：三端点 paths 齐全、goal/anchor nullable=true、中文 schema 描述 UTF-8 正常；后端保持运行供任务 4 生成。
- [x] 4. **前端工具链与类型替换**：npm i -D openapi-typescript；package.json 加 gen:api 脚本；运行 npm run gen:api 生成 src/lib/api-schema.d.ts（核对含 TodayResponse/TodayView/GoalView/CheckInRequest）；todayApi.ts 手写接口替换为 components 别名（TodayData 导出名保留）；逐字段语义核对（goal/anchor 含 null）；npm test 36/36 绿 + npm run build 通过（tsc 类型对齐证据）。
- [x] 5. **REFACTOR 与文档同步**：grep 确认 frontend/src 无手写后端字段接口残留（todayApi 仅别名引用）；AGENTS.md 类型对齐小节过渡条款替换为正式流程（改后端同变更跑 npm run gen:api + 测试构建绿）；重跑 mvn test 全绿 + npm test 36/36 + build 通过。
- [x] 6. **端到端冒烟**：浏览器 390×844 打开 5173：今日焦点区正常取数渲染 → 点主按钮打卡成功完成态 → 恢复种子态（DELETE 当日记录、goal active、GET today checkedIn=false）；截图 codegen-smoke.png 存变更目录。证明类型替换零行为变化。