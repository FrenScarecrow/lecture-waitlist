@echo off
chcp 65001 >nul
setlocal
set ROOT=%~dp0

echo ==^> [1/2] 构建前端（npm ci ^&^& npm run build）
pushd "%ROOT%lecture-waitlist-front"
call npm ci
if errorlevel 1 exit /b 1
call npm run build
if errorlevel 1 exit /b 1
popd

echo ==^> [2/2] 构建后端（mvn clean package）
pushd "%ROOT%lecture-waitlist-backend"
call mvn clean package
if errorlevel 1 exit /b 1
popd

echo ==^> 构建完成
