FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -q -pl ${MODULE} -am package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
ARG MODULE
WORKDIR /app
RUN useradd -r app && chown app /app
COPY --from=build /src/${MODULE}/target/*.jar app.jar
USER app
ENTRYPOINT ["java", "-jar", "app.jar"]
