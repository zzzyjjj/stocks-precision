# syntax=docker/dockerfile:1.7
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MAVEN_MIRROR_URL=
ENV MAVEN_OPTS="-Xmx512m -XX:MaxMetaspaceSize=256m"
WORKDIR /build
COPY stocks-web/pom.xml ./pom.xml
COPY stocks-web/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    set -e; \
    MVN_ARGS=""; \
    if [ -n "$MAVEN_MIRROR_URL" ]; then \
      printf '%s' "<settings><mirrors><mirror><id>stocks-mirror</id><mirrorOf>central</mirrorOf><url>$MAVEN_MIRROR_URL</url></mirror></mirrors></settings>" > /tmp/maven-settings.xml; \
      MVN_ARGS="-s /tmp/maven-settings.xml"; \
    fi; \
    mvn $MVN_ARGS -B -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --home-dir /app app
WORKDIR /app
COPY --from=build /build/target/stocks-web-0.0.1-SNAPSHOT.jar ./app.jar
RUN chown -R app:app /app
USER app
EXPOSE 6060
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
