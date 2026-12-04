FROM eclipse-temurin:25-jre

WORKDIR /app
COPY build/libs/*.jar server.jar

EXPOSE 25565/tcp

ENV ENVIRONMENT=PRODUCTION

ENTRYPOINT ["java", "-jar", "server.jar"]
