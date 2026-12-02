@echo off
setlocal

echo Lecture waitlist - bootstrap (local MySQL main path)
echo Set DB_URL / DB_USER / DB_PASSWORD in this window before running.

if not defined DB_URL (
  echo [ERROR] Missing DB_URL; see .env.example
  exit /b 1
)
if not defined DB_USER (
  echo [ERROR] Missing DB_USER; see .env.example
  exit /b 1
)
if not defined DB_PASSWORD (
  echo [ERROR] Missing DB_PASSWORD; see .env.example
  exit /b 1
)

echo Environment variables OK. This script validates only; it does NOT create the database.
echo If the database does not exist, run this first with a MySQL client (use the database name from DB_URL):
echo   CREATE DATABASE IF NOT EXISTS `lecture_waitlist` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
echo Next (Flyway migrates and seeds accounts on application startup):
echo   cd lecture-waitlist-backend
echo   mvn spring-boot:run
