---
title: '0-3 学生个人中心（F-3）'
type: 'feature'
created: '2026-12-02'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'b34ae46f7a898e0ecfc90f74d117ed17c9f83d5c'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-0-context.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 学生登录后只能在 `/student` 查看讲座列表并执行报名/候补操作，但无法集中查看「我报了哪些讲座、我在候补队列第几位、是否收到补位/清空通知」。站内通知目前只写不读，学生看不到任何通知，也无从标记已读。

**Approach:** 新增学生个人中心：报名列表、候补列表（含读时计算的顺序号）、通知列表（倒序、未读数、点击已读）。后端提供 `/api/student/**` 接口并严格按会话用户过滤；前端在学生端以「讲座列表 / 我的中心」页签呈现。

## Boundaries & Constraints

**Always:**

- 数据范围只由会话中的 `UserPrincipal.id()` 决定，禁止接受前端传入的 studentId；标记已读必须同时匹配通知 id 与当前用户 id。
- 复用统一 envelope、`BizException`、`GlobalExceptionHandler`；401/403 由 `SecurityConfig` 输出。
- 顺序号必须沿用既有口径：`CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id` 的 `ROW_NUMBER()`，读时计算、不落库（规则 12）。
- 通知列表按 `created_at DESC, id DESC` 倒序；未读数 = `is_read = false` 行数，读时 `COUNT`。
- 时间存 UTC、展示转 Asia/Shanghai（规则 7）；UI 沿用 Element Plus 与现有页面样式。

**Never:**

- 不新增 Flyway 迁移，不改 V1/V2 与任何表结构；notification 无 `lecture_id`，不做通知跳转。
- 不改既有端点契约与 1.x/2.x 业务逻辑；不引入新依赖、状态管理库或分页框架。
- 不实现「全部已读」、删除通知、搜索、分页等故事未要求的能力。
- 不把未读数写成冗余列（规则 6 精神）。

**Decisions:** 页面组织采用「/student 内页签」方案：现有讲座列表保留为「讲座列表」页签，「我的中心」为独立组件嵌入第二页签；不新增路由。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 查看我的报名 | 学生会话，有 N 条 `registration` | 200 envelope，仅本人报名（讲座标题/时间/地点/来源/报名时间） | N/A |
| 查看我的候补 | 学生会话，候补若干场 | 200，含每场顺序号与讲座信息，顺序与 `ROW_NUMBER` 口径一致 | N/A |
| 查看通知 | 学生会话 | 200，`{unreadCount, items}`；items 倒序；unreadCount = 未读行数 | N/A |
| 点击未读通知 | `POST /notifications/{id}/read`，id 属于本人 | 200，该行 `is_read=1`，返回最新 unreadCount（减一） | N/A |
| 点击已读/重复点击 | 同上 | 200 幂等，unreadCount 不变 | N/A |
| 标记他人或不存在的通知 | id 不属于本人 | 404 `NOT_FOUND` envelope，不泄露存在性 | `BizException` |
| 未登录 / 管理员访问 | 无会话 / admin 会话 | 401 / 403 envelope（SecurityConfig 输出） | 入口/拒绝处理器 |
| 无任何数据 | 学生无报名/候补/通知 | 200 空数组；unreadCount=0；前端显示空态 | N/A |

</frozen-after-approval>

## Code Map

- `lecture-waitlist-backend/src/main/java/com/lecturewaitlist/controller/StudentCenterController.java` -- 新建，`@RequestMapping("/api/student")`：`GET /registrations`、`GET /waitlist`、`GET /notifications`、`POST /notifications/{id}/read`；当前用户 id 复用 `LectureController.principalId`（L62-68）的 `UserPrincipal.id()` 模式。
- `lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/StudentCenterService.java` -- 新建：三个只读方法委托 Mapper；`markRead` 先 `findByIdAndUserId` 校验归属，未命中抛 `BizException("NOT_FOUND", ..., HttpStatus.NOT_FOUND)`，再置已读并返回最新未读数。
- `lecture-waitlist-backend/src/main/java/com/lecturewaitlist/domain/` -- 新增 record：`MyRegistrationItem`（lectureId、title、startAt、endAt、location、speaker、type、source、registeredAt）、`MyWaitlistItem`（lectureId、title、startAt、endAt、location、speaker、type、seq、cohort、joinedAt）、`StudentNotificationView`（id、text、isRead、createdAt）、`NotificationListView`（unreadCount、items）。
- `.../mapper/RegistrationMapper.java` + `.../resources/mapper/RegistrationMapper.xml` -- 新增 `findByStudentId`：join `lecture`，列集合参考 `LectureMapper.xml` L16-49，按 `l.start_at, l.id` 排序。
- `.../mapper/WaitlistMapper.java` + `.xml` -- 新增 `findByStudentId`：复用 `findSeqNumber`（XML L70-84）的 `ROW_NUMBER() OVER (PARTITION BY lecture_id ORDER BY ...)` 计算 seq，再 join `lecture`。
- `.../mapper/NotificationMapper.java` + `.xml` -- 新增 `findByUserId`、`countUnreadByUserId`、`findByIdAndUserId`、`markReadByIdAndUserId`；既有 `insert`（L6-12）不动。
- `.../config/SecurityConfig.java` -- 在通用 `/api/**` 规则（L48）前插入 `requestMatchers("/api/student/**").hasRole("student")`。
- `lecture-waitlist-backend/src/test/java/com/lecturewaitlist/StudentCenterControllerTest.java` -- 新建 `@WebMvcTest` 切片（参考 `WaitlistAuditControllerTest`）：student 200、admin 403、匿名 401、markRead 404 与幂等。
- `lecture-waitlist-backend/src/test/java/com/lecturewaitlist/StudentCenterMapperTest.java` -- 新建 H2 集成测试（参考 `WaitlistAuditRoundTripTest` 与 `src/test/resources/*-schema.sql`）：验证 join 字段、seq 口径、倒序、未读计数。
- `lecture-waitlist-front/src/components/StudentCenter.vue` -- 新建：报名/候补/通知三区块 + 刷新 + 空态 + 未读徽标 + 点击未读通知置已读；复用 `request`/`ApiError` 与 `StudentHome.vue` L242-254 的上海时间格式化。
- `lecture-waitlist-front/src/views/StudentHome.vue` -- 用 `el-tabs` 包裹现有讲座内容为「讲座列表」，新增「我的中心」页签嵌入 `StudentCenter`。
- `lecture-waitlist-front/src/router/index.ts` -- 不改：页签方案复用现有 `/student` 路由与守卫。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/MyRegistrationItem.java`、`MyWaitlistItem.java`、`StudentNotificationView.java`、`NotificationListView.java` -- 新增视图 record -- 只暴露展示所需字段，避免泄露 userId。
- [x] `.../mapper/RegistrationMapper.java/.xml` -- 新增 `findByStudentId` -- 我的报名数据源。
- [x] `.../mapper/WaitlistMapper.java/.xml` -- 新增 `findByStudentId`（含 ROW_NUMBER seq）-- 我的候补与顺序号。
- [x] `.../mapper/NotificationMapper.java/.xml` -- 新增查询/未读计数/归属查询/置已读四个方法 -- 通知读取与已读。
- [x] `.../service/StudentCenterService.java` -- 组合读逻辑与 markRead 归属校验 -- 业务边界与 404。
- [x] `.../controller/StudentCenterController.java` -- 四个 `/api/student` 端点 -- 仅本人数据。
- [x] `.../config/SecurityConfig.java` -- `/api/student/**` 仅 student -- 规则 14。
- [x] `.../src/test/java/.../StudentCenterControllerTest.java` -- 权限与契约切片测试 -- 覆盖 200/401/403/404/幂等。
- [x] `.../src/test/java/.../StudentCenterMapperTest.java` -- H2 集成测试 -- 覆盖 SQL join、seq、倒序、未读计数。
- [x] `lecture-waitlist-front/src/components/StudentCenter.vue` -- 三区块 UI 与交互 -- 满足 AC 1-6 的展示与已读。
- [x] `lecture-waitlist-front/src/views/StudentHome.vue` -- 增加「讲座列表 / 我的中心」页签入口 -- 学生可达个人中心。

**Acceptance Criteria:**

- Given 学生已登录且有报名记录，when 打开个人中心，then 报名列表展示其全部报名及讲座标题/时间，且不含他人记录。
- Given 学生在某场候补队列中，when 查看候补列表，then 显示该场顺序号，且与 `(cohort, sort_ts, id)` 排序一致。
- Given 学生有 N 条未读通知，when 查看通知列表，then 通知按时间倒序且未读数显示 N。
- Given 一条未读通知，when 点击该通知，then 该通知变为已读、未读数减一，刷新后仍一致。
- Given 一条已读通知，when 再次点击，then 未读数不变且无错误提示。
- Given 通知 id 属于他人，when 调用标记已读，then 返回 404 且不泄露存在性。
- Given 管理员或未登录用户，when 访问 `/api/student/**`，then 分别返回 403/401 envelope。
- Given 学生无任何报名/候补/通知，when 打开个人中心，then 三个区块显示空态且未读数为 0。

## Implementation Notes

- MyBatis 构造器映射 record 的参数需用包装类型：`MyWaitlistItem.seq` 用 `Integer`、`StudentNotificationView.isRead` 用 `Boolean`；用原始类型会在运行时抛 `NoSuchMethodException`，JSON 契约不变。
- 时间映射复用既有 `com.lecturewaitlist.handler.UtcInstantTypeHandler`，未新增类型处理器。
- H2 Mapper 集成测试复用 `src/test/resources/cancelpromotion-schema.sql`（已含 lecture/registration/waitlist_entry/notification），未新增 schema 文件。
- 后端 `mvn test`：217 项通过（新增 8 项切片 + 4 项 H2），0 失败；前端 `npm run build` 成功（仅既有 chunk 体积提示）。
- 未做真实 MySQL + 浏览器端手工冒烟（本环境无 DB 凭据）；Verification 中的手动检查项仍建议在联调环境执行一次。
- 评审补丁：`notifications()` 加 `@Transactional(readOnly = true)`；候补列表排序补 `l.id` 稳定兜底；`markReadByIdAndUserId` 注释改为不承诺影响行数；新增 `StudentCenterServiceTest`（归属 404、未读数递减、幂等）。复跑 `mvn test` 共 220 项全部通过，`npm run build` 成功。

## Spec Change Log

## Review Triage Log

- B1 孤儿行被 INNER JOIN 隐藏 — false：应用无删除 lecture 的路径（无 DeleteMapping/无 delete lecture SQL），报名/候补行不会失去讲座，不可达场景不构成缺陷。
- B2 缺少 student_id 索引 — low：V1 仅有 `uq(lecture_id, student_id)` 与 `idx_*_lecture_id`，按 student_id 查询无法走索引；单机小数据量下影响可忽略，新增索引需迁移（意图禁止）→ defer。
- B3 窗口函数全表排名 — false：seq 必须对同一讲座全体候补排序才正确，先按 student_id 过滤会让所有人 seq=1；当前数据规模可接受。
- B4 候补排序缺稳定兜底 — low：`ORDER BY l.start_at, ranked.seq` 在 start_at 相同时跨讲座顺序不稳定，补 `l.id` 即可 → patch。
- B5 通知明细与未读数非同一快照 — low：`notifications()` 两次自动提交查询可能读到不同快照；加 `@Transactional(readOnly = true)` 即可 → patch（与 E1 同根）。
- B6 注释承诺影响行数语义 — low：返回值未被使用，且语义依赖 Connector/J 配置；改为准确注释 → patch。
- B7 归属校验 TOCTOU — false：UPDATE 同时匹配 id 与 user_id，校验后状态变化也不会写他人数据；无删除通知路径，无可达危害。
- B8 SELECT * 风格不一致 — false：项目已配置 `map-underscore-to-camel-case: true`，`getIsRead()` 断言已实际执行映射；无具体危害。
- B9 前端三接口全有或全无 — low：三接口同源同鉴权，单接口失败少见；按区块降级需新增多份状态，超出直接修正范围 → 拒绝。
- B10 401 不跳登录页 — false：与既有 StudentHome 行为一致；全局 401 处理已在 0-2 评审中明确排除，页面有登出入口。
- B11 未知枚举回落误标 — false：`source`/`cohort` 仅由本应用写入 direct/promoted、front/normal，非法值无写入路径。
- B12 页签无未读徽标 — false：意图只要求个人中心内展示未读数，通知区块已展示；页签徽标不在意图内。
- B13 页签状态不进 URL — false：决策明确不新增路由，页签状态持久化不在意图内。
- B14 死类名与布局未验证 — false：未使用 class 不产生行为；布局属人工冒烟项，已列入 Verification 手动检查。
- B15 构建成功≠类型正确 — false：项目既有约定仅 `vite build` 且不引入前端测试依赖（spec Never），属范围外流程差异。
- B16 测试夹具复用与弱断言 — low：复用 schema 是仓库既有测试模式，`getIsRead()` 已断言映射；隔离夹具属测试基建改进 → 拒绝。
- B17 sprint-status 与 spec 状态不一致 — false：step-04 会同步 review 状态，属流程中间态。
- B18 principalId 重复 — low：LectureController 已有同一私有方法，本故事是第二次复制；抽取会改动范围外控制器 → defer。
- B19 通知接口无上限 — low：通知随补位/清空增长且无清理机制，故事明确不做分页；属数据生命周期设计问题 → defer。
- B20 视图缺少判断前景的信息 — false：故事只要求顺序号与讲座展示字段，候补总人数/截止状态不在意图内。
- B21 矩阵缺非法 id/空文本 — false：修复需改冻结矩阵（评审规则拒绝）；非数字 id 已由 GlobalExceptionHandler 映射 400。
- E1 通知列表与计数非原子 — low：与 B5 同根，按 B5 的 patch 一并修复。
- E2 连击未读通知导致徽标过期 — low：需快速连击不同未读项且响应乱序才触发，刷新即恢复；修复需新增 pending 状态 → 拒绝。
- E3 刷新与置已读竞态 — low：与 E2 同根（前端无请求序号），概率低且可刷新恢复 → 拒绝。
- E4 切回页签数据过期 — false：Design Notes 明确采用手动刷新按钮，页签切换不要求自动重载。
- VG1 服务层 markRead 未被任何测试执行 — patch：控制器测试自造异常、Mapper 测试只测单条 SQL；新增 `StudentCenterServiceTest` 覆盖归属 404、未读数递减与幂等。

## Design Notes

- 报名/候补列表展示本人全部行（含已结束讲座），因为行仍存在于数据库，符合「与数据库一致」；以讲座时间列帮助识别。
- 通知列表接口一次返回 `{unreadCount, items}`，避免第二次请求；置已读接口返回最新未读数，前端据此更新徽标。
- 通知无 `lecture_id`，点击只做已读，不做跳转。
- 排序：报名按 `l.start_at, l.id`；候补按 `l.start_at, seq`；通知按 `created_at DESC, id DESC`。
- 数据量小，不做分页；刷新按钮手动重载，与现有讲座列表交互一致。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn test` -- expected: 全部通过（含新增切片与 H2 测试）
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功

**Manual checks (if no CLI):**

- 启动后端（`mvn spring-boot:run`）与学生端：student 登录 → 个人中心三区块数据正确；点击未读通知未读数减一；admin 直接访问 `/api/student/notifications` 得到 403。
