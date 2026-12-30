# syntax=docker/dockerfile:1
# The API, and the step that migrates the database before a rollout (infra/deploy). Built by infra/deploy/images.sh.

# Java runs anywhere, so it is compiled on the building machine's own architecture.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk-noble AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
# The tests ran before (CI: backend.yml); they need Docker.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -B -Dmaven.test.skip=true package \
 && cp target/condo-backend-api-*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --destination /app

FROM eclipse-temurin:25-jre-noble
RUN useradd --system --uid 10001 --no-create-home condoride
WORKDIR /app
# The libraries change rarely, so they are a layer of their own.
COPY --from=build /app/lib lib
COPY --from=build /app/app.jar app.jar
USER 10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8095
ENTRYPOINT ["java", "-jar", "app.jar"]
