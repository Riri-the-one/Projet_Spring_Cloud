FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace
COPY . .
RUN sed -i 's/\r$//' mvnw && bash mvnw -B -ntp -pl services/telegram-bot-service -am package -DskipTests

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/services/telegram-bot-service/target/*.jar app.jar
USER 10001:10001
HEALTHCHECK --start-period=40s CMD curl -fsS http://localhost:${SERVER_PORT:-8091}/actuator/health || exit 1
ENTRYPOINT ["java","-jar","app.jar"]
