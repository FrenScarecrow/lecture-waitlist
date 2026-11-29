#!/usr/bin/env bash
set -euo pipefail

# 一条命令构建（规则 20）：前端 + 后端
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "==> [1/2] 构建前端（npm ci && npm run build，产物落入后端 static/）"
cd "$ROOT/lecture-waitlist-front"
npm ci
npm run build

echo "==> [2/2] 构建后端（mvn clean package）"
cd "$ROOT/lecture-waitlist-backend"
mvn clean package

echo "==> 构建完成"
