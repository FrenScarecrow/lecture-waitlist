#!/usr/bin/env bash
set -euo pipefail

# 讲座报名与候补系统 — 启动引导（本地 MySQL 主路径）
# 用法：仓库根目录执行 `./scripts/bootstrap.sh`，随后 `cd lecture-waitlist-backend && mvn spring-boot:run`

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# 1. 加载 .env（若存在；真实凭据不放仓库，见 .env.example）
if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

# 2. 校验环境变量
: "${DB_URL:?缺少 DB_URL，请按 .env.example 设置}"
: "${DB_USER:?缺少 DB_USER，请按 .env.example 设置}"
: "${DB_PASSWORD:?缺少 DB_PASSWORD，请按 .env.example 设置}"

# 3. 解析并确保数据库存在（若本机有 mysql CLI）
DB_HOST=$(printf '%s' "$DB_URL" | sed -nE 's#^jdbc:mysql://([^:/]+).*#\1#p')
DB_NAME=$(printf '%s' "$DB_URL" | sed -nE 's#^jdbc:mysql://[^/]+/([A-Za-z0-9_]+).*#\1#p')
DB_HOST="${DB_HOST:-127.0.0.1}"

if command -v mysql >/dev/null 2>&1 && [ -n "$DB_NAME" ]; then
  echo ">> 确保数据库 ${DB_NAME} 存在（utf8mb4）..."
  MYSQL_PWD="$DB_PASSWORD" mysql -h"$DB_HOST" -u"$DB_USER" \
    -e "CREATE DATABASE IF NOT EXISTS \`${DB_NAME}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
else
  echo ">> 未检测到 mysql CLI 或无法解析库名，跳过自动建库（若库已存在可忽略）。"
fi

echo ">> 环境就绪。下一步（应用启动时 Flyway 自动迁移建表并 seed 账号）："
echo "   cd lecture-waitlist-backend && mvn spring-boot:run"
