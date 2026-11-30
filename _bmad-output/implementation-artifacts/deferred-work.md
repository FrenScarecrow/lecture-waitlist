# 延迟工作（Deferred Work）

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 让 `LectureMapper` 测试跑在真实 Flyway `V1__schema.sql` 上，消除 H2 手写副本与迁移的漂移风险。
  evidence: V1 含 `ENGINE/CHARSET/COLLATE/COMMENT/ROW_FORMAT` 等 H2（MODE=MySQL）不支持的语法，且本机无 Docker 无法走 Testcontainers/真实 MySQL；当前 `lecturemapper-schema.sql` 列映射忠实、但 V1 列变更会漏检，需一次测试基础设施决策（Flyway-on-H2 兼容化或引入 Testcontainers）。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 为 `AdminHome.vue` 的发布表单补前端组件/端到端测试，锁定实际 POST 体（时间序列化、可选字段 null 折叠）。
  evidence: D-010 已确立「仅后端 JUnit，前端测试框架属范围外」，故本次不引入 vitest/Playwright；后端 `LectureControllerTest` 只锁定后端解析器、未锁定前端序列化器。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 对真实 MySQL 跑一次端到端验证，确认 `UtcInstantTypeHandler` 的 DATETIME UTC 落库与回读。
  evidence: 本机无 DB 凭据，`mvn spring-boot:run` 未执行；UTC 处理器当前仅由 H2 往返断言覆盖，且该断言在 JVM TZ=UTC 下无法区分自定义 handler 与内置。
