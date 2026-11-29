# 可选：Docker 镜像构建（不作为验收前提；本机无 Docker，未验证）
# 阶段 1：构建前端（产物落入后端 static/）
FROM node:20-alpine AS front-build
WORKDIR /app
COPY lecture-waitlist-front/package*.json ./lecture-waitlist-front/
RUN cd lecture-waitlist-front && npm ci
COPY lecture-waitlist-front/ ./lecture-waitlist-front/
RUN cd lecture-waitlist-front && npm run build

# 阶段 2：构建后端（可执行 jar）
FROM maven:3.9-eclipse-temurin-21 AS backend-build
WORKDIR /app
COPY lecture-waitlist-backend/pom.xml ./lecture-waitlist-backend/
RUN cd lecture-waitlist-backend && mvn -q -B dependency:go-offline
COPY lecture-waitlist-backend/src ./lecture-waitlist-backend/src
COPY --from=front-build /app/lecture-waitlist-backend/src/main/resources/static ./lecture-waitlist-backend/src/main/resources/static
RUN cd lecture-waitlist-backend && mvn -q -B clean package -DskipTests

# 阶段 3：运行
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=backend-build /app/lecture-waitlist-backend/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
