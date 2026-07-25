FROM eclipse-temurin:17-jre
COPY target/notification-service-*.jar /app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
