---
title: '1-4 取消报名'
type: 'feature'
created: '2026-11-30'
status: 'review'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 79ef50e20cbc3008fb85227a271484b813c81487
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 学生报名后无法反悔——报名窗口内误报或改主意都无法取消，名额被白白占用。取消报名是「报名 → 取消 → 补位」闭环的中间一环，本故事先交付「释放名额」，补位由 2-2 接入。

**Approach:** 新增学生端 `POST /api/lectures/{id}/cancel`：写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行，锁后校验报名窗口，再硬删除该学生的 `registration` 行（释放名额）。为让前端能显示「报名 / 取消报名」切换，列表接口增返回「当前学生是否已报名」字段（`registered`）。

## Boundaries & Constraints

**Always:**

- 写事务第一步必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行，之后才允许删行（规则 3/17）。
- 硬删除 `registration` 行（ADR-004）：`DELETE … WHERE lecture_id = ? AND student_id = ?`，释放名额（`COUNT(*)` 派生 -1）；本故事**不**调用 `promoteOne()`（补位属 2-2）。
- 取消窗口与报名一致：`reg_open_at ≤ now < reg_deadline` 才可取消；窗口外（报名开始前/截止后，含已开始/已结束）拒绝 `REG_WINDOW_CLOSED`（409）。
- 只能通过 `LectureService.cancelRegistration()` 服务方法改 `registration`（规则 4）；学生身份从 session 解析，接口学生专用，admin 403（规则 14）。
- 未报名（删 0 行）或讲座不存在 → 404 `NOT_FOUND`。
- 列表 `GET /api/lectures` 增返回 `registered`（当前学生是否已报名，布尔），供前端「报名 / 取消报名」切换；时间 UTC、`Clock` 注入（规则 7/19）。

**Never:**

- 不新增 Flyway 迁移、不加计数列、不改表结构。
- 不实现补位 `promoteOne()`（2-2）；不实现候补（epic 2）。
- 不写 `audit_log`（关键操作日志属 3-3）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 取消成功 | 窗口内 + 该学生已报名 | 200，硬删除 `registration` 行，报名数 -1 | N/A |
| 未报名 | 窗口内 + 该学生未报名 | 404 `NOT_FOUND` | 删除影响 0 行 |
| 报名开始前 | `now < reg_open_at` | 409 `REG_WINDOW_CLOSED` | 窗口校验 |
| 报名截止后 | `now ≥ reg_deadline` | 409 `REG_WINDOW_CLOSED` | 窗口校验 |
| 讲座不存在 | lecture id 无对应行 | 404 `NOT_FOUND` | 锁行返回空 |
| 未认证 | 无会话 | 401 `UNAUTHORIZED` envelope | SecurityConfig |
| 非学生 | admin 会话 | 403 `FORBIDDEN` envelope | SecurityConfig |

</frozen-after-approval>

## Code Map

- `.../db/migration/V1__schema.sql` -- `registration`（`UNIQUE(lecture_id, student_id)`）已就位；1-4 只删行，不新增迁移。
- `.../mapper/LectureMapper.java` + `LectureMapper.xml` -- `lockLectureById`（FOR UPDATE）复用；`findNotEndedWithRemaining` 增 `registered`（当前 student 是否已有报名行）。
- `.../domain/LectureListItem.java` -- 增 `registered` 字段。
- `.../mapper/RegistrationMapper.java` + `RegistrationMapper.xml` -- 增 `deleteByLectureAndStudent(lectureId, studentId)`（返回影响行数）。
- `.../service/LectureService.java` -- 增 `cancelRegistration(lectureId, studentId)`：锁行 → 窗口校验 → 删行（0 行 → 404）；`list(studentId)` 传当前用户 id 算 `registered`。
- `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/cancel`；`GET /api/lectures` 传 principal id。
- `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/cancel` → `hasRole("student")`。
- 前端 `src/views/StudentHome.vue` -- 「报名」/「取消报名」按钮按 `registered` + 报名状况切换；取消成功刷新、失败提示。
- 测试 `.../RegistrationMapperTest.java`、`.../LectureCancelControllerTest.java`（新）、列表 `registered` 断言。

## Tasks & Acceptance

**Execution:**

- [x] `.../mapper/RegistrationMapper.java` + `.../resources/mapper/RegistrationMapper.xml` -- 增 `deleteByLectureAndStudent`（返回 int）-- 硬删除报名行
- [x] `.../domain/LectureListItem.java` -- 增 `registered`（boolean）-- 列表「已报名」标记
- [x] `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- `findNotEndedWithRemaining` 增 `registered`（`MAX(CASE WHEN r.student_id = #{studentId} THEN 1 ELSE 0 END)`）-- 派生当前学生报名标记
- [x] `.../service/LectureService.java` -- 增 `cancelRegistration(lectureId, studentId)`；`list(studentId)` 传 id -- 取消业务 + 列表 registered
- [x] `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/cancel`；`GET` 传 principal id -- 取消接口
- [x] `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/cancel` → `hasRole("student")` -- 学生专用
- [x] 前端 `src/views/StudentHome.vue` -- 「报名」/「取消报名」按钮按 `registered` 切换，取消成功刷新、失败提示 -- 取消交互
- [x] `.../RegistrationMapperTest.java` -- H2：deleteByLectureAndStudent SQL -- Mapper 验证
- [x] `.../LectureCancelControllerTest.java` -- `@WebMvcTest`：200 取消、404 未报名/讲座不存在、409 窗口外、401、403、列表 `registered` -- HTTP 契约 + I/O 边界

**Acceptance Criteria:**

- Given 窗口内且该学生已报名，when `POST /api/lectures/{id}/cancel`，then 200 硬删除该 `registration` 行、报名数 -1。
- Given 窗口内但该学生未报名，when 取消，then 404 `NOT_FOUND`。
- Given `now < reg_open_at` 或 `now ≥ reg_deadline`，when 取消，then 409 `REG_WINDOW_CLOSED`。
- Given 讲座不存在，when 取消，then 404 `NOT_FOUND`。
- Given 未认证，when 取消，then 401；Given admin，when 取消，then 403。
- Given 列表查询，when 当前学生已报名某场，then 该场 `registered = true`。
- Given 核查代码，when 检查，then 取消写事务第一条 SQL 是 `FOR UPDATE` 锁 `lecture` 行、未调 `promoteOne()`、删行只经 `cancelRegistration()`。

## Implementation Notes

## Spec Change Log

## Review Triage Log

## Design Notes

- **先锁后删（规则 3/17）**：取消事务第一条 SQL 锁 `lecture` 行，为 2-2 在同一事务内接入 `promoteOne()` 预留锁序（届时「取消 -1 + 补位 +1」在同一事务完成）。
- **本故事只释放名额**：`cancelRegistration()` 只做 `DELETE`，不查询候补、不补位；2-2 接入后取消存在候补者时才 `promoteOne()`。
- **`registered` 派生而非落库**：列表用 `MAX(CASE WHEN r.student_id = #{studentId} …)` 对 `LEFT JOIN registration` 派生，不新增字段/表。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增取消 Mapper/Controller 测试通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: student 取消成功释放名额、未报名/窗口外返回对应错误

**Manual checks (if no CLI):**

- 学生报名后列表按钮变「取消报名」，点取消 → 成功、余量 +1；未报名场次无取消按钮；窗口外取消 → 拒绝。
