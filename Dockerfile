FROM eclipse-temurin:21-jre
WORKDIR /app
COPY build/libs/durable-workflow-orchestration-engine-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
