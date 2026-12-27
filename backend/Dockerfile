FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S krik && adduser -S krik -G krik
WORKDIR /app
COPY --from=build /app/target/krikbuzz-live-1.0.0.jar app.jar
USER krik
EXPOSE 8080
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75","-jar","app.jar"]
