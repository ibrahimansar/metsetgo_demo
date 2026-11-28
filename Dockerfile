# One image, one service: the React client is built and bundled into the
# Spring Boot jar, which serves both the app and its API on $PORT.

# --- client --------------------------------------------------------------
FROM node:20-alpine AS client
WORKDIR /app/client
COPY client/package.json client/package-lock.json ./
# The lockfile was written against a private registry; fetch from the public one.
RUN npm ci --registry=https://registry.npmjs.org --replace-registry-host=always --no-audit --no-fund
COPY client/ ./
RUN npm run build

# --- server --------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS server
WORKDIR /app/server
COPY server/pom.xml ./
RUN mvn -q -B dependency:go-offline
COPY server/src ./src
COPY --from=client /app/client/dist ./src/main/resources/static
RUN mvn -q -B package -DskipTests

# --- run -----------------------------------------------------------------
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=server /app/server/target/medsetgo-server-*.jar app.jar
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
CMD ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
