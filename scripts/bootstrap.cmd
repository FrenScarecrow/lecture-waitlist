@echo off
setlocal

echo 讲座报名与候补系统 — 启动引导（本地 MySQL 主路径）
echo 提示：请先按 .env.example 设置环境变量 DB_URL / DB_USER / DB_PASSWORD

if "%DB_URL%"=="" (
  echo [错误] 缺少环境变量 DB_URL，请按 .env.example 设置
  exit /b 1
)
if "%DB_USER%"=="" (
  echo [错误] 缺少环境变量 DB_USER，请按 .env.example 设置
  exit /b 1
)
if "%DB_PASSWORD%"=="" (
  echo [错误] 缺少环境变量 DB_PASSWORD，请按 .env.example 设置
  exit /b 1
)

echo 环境就绪。下一步（应用启动时 Flyway 自动迁移建表并 seed 账号）：
echo   cd lecture-waitlist-backend
echo   mvn spring-boot:run
