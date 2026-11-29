# 讲座报名与候补系统（lecture-waitlist）

基于 Vue 3 + Spring Boot 4 + MyBatis + MySQL 的讲座报名与候补系统。核心：并发正确性（不超卖、不双占）+ 候补状态机（按序、幂等、可审计）。

## 技术栈

- 前端：Vue 3 + Vite + TypeScript（hash 路由）
- 后端：Spring Boot 4.1 + MyBatis（XML Mapper）+ Flyway + Java 21
- 数据库：MySQL 8.0+（开发环境 8.0.19，部署目标 8.4 LTS）

## 环境要求

- JDK 21
- Maven 3.9+
- Node.js 20+（npm 10+）
- MySQL 8.0+（本地或远程）

## 配置数据库连接

凭据通过环境变量传入，不写进代码或配置文件：

- `DB_URL`：如 `jdbc:mysql://localhost:3306/lecture_waitlist?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC`
- `DB_USER`：数据库用户
- `DB_PASSWORD`：数据库密码

可复制 `.env.example` 为 `.env` 并按需填写（`.env` 已被 gitignore，勿提交）。

## 一条命令构建

```bash
./build.sh      # Linux / macOS / Git Bash
```

或 Windows cmd：

```cmd
build.cmd
```

等价于：前端 `npm ci && npm run build`（产物落入后端 `src/main/resources/static/`），后端 `mvn clean package`。

## 启动（主路径：本地 MySQL + bootstrap + mvn spring-boot:run）

```bash
./scripts/bootstrap.sh     # 准备数据库（校验环境变量 / 建库）
cd lecture-waitlist-backend
mvn spring-boot:run        # 启动，Flyway 自动迁移建表并 seed 账号
```

启动后访问 <http://localhost:8080/> 即可看到登录页。

## 初始账号

| 角色   | 用户名      | 密码         |
| ------ | ----------- | ------------ |
| 管理员 | `admin`     | `admin123`   |
| 学生   | `20260001`  | `student123` |
| 学生   | `20260002`  | `student123` |
| 学生   | `20260003`  | `student123` |

> 登录鉴权在故事 0-2 实现；本故事仅提供登录页外壳与账号 seed。

## 可选：Docker

提供 `docker-compose.yml`（`backend` + `mysql` 两容器），标注为**可选**、不作为验收前提；本机无 Docker 时使用上面的本地 MySQL 主路径。
