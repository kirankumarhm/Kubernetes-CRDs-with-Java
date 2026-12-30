FROM eclipse-temurin:17-jre
COPY target/webapp-operator-1.0.0.jar /app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "/app.jar"]
