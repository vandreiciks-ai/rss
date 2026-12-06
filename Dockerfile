# RSS Reader for Render (or any Docker host). Serves the site at the root, e.g. https://rssfeedscreen.com/
# Build locally:  docker build -t rss .
# Run locally:    docker run -p 8080:8080 -e DB_URL=... -e DB_USERNAME=... -e DB_PASSWORD=... rss

# ---- 1. Frontend (React/Vite) -> backend/src/main/resources/static
FROM node:20-bookworm-slim AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN VITE_BASE_PATH=/ npm run build

# ---- 2. Backend (Spring Boot WAR, executable with embedded Tomcat)
FROM maven:3.9-eclipse-temurin-21 AS backend
WORKDIR /app/backend
COPY backend/pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
COPY --from=frontend /app/backend/src/main/resources/static ./src/main/resources/static
RUN mvn -B -q -DskipTests package

# ---- 3. Runtime
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
WORKDIR /app
COPY --from=backend /app/backend/target/rss.war app.war
USER app

# Site at the domain root, real visitor IP from Render's proxy, admin only with RSS_ADMIN_TOKEN
ENV RSS_CONTEXT_PATH="" \
    RSS_FORWARD_HEADERS=native \
    RSS_ADMIN_ALLOW_LOCALHOST=false \
    RSS_LOG_LEVEL=INFO \
    JAVA_OPTS="-XX:MaxRAMPercentage=65 -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080
# Render sets PORT; server.port reads it (8080 when unset)
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.war"]
