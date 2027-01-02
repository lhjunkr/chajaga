# jar 는 이미지 밖에서 먼저 만든다. CI 는 테스트를 통과한 jar 를 그대로 넣고, 로컬은 ./gradlew bootJar 다음에 docker build 한다.
# 이미지 안에서 빌드하면 매번 의존성을 새로 받아 Maven Central 의 요청 제한(429)에 걸린다.
FROM eclipse-temurin:21-jre
WORKDIR /app

# 이미지를 만든 커밋 7자리. CI 가 --build-arg 로 넣고, /health 가 이 값을 보여 준다. 로컬 빌드는 local.
ARG APP_VERSION=local
ENV APP_VERSION=${APP_VERSION}

COPY build/libs/policy-match-0.0.1-SNAPSHOT.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-Xms128m", "-Xmx384m", "-jar", "app.jar"]
