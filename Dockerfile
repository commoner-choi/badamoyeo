# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk AS builder
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY src/main src/main
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon bootJar
# 라이브러리와 애플리케이션을 나눠 꺼낸다. 코드만 바뀌면 아래 application 레이어만 새로 만들어진다.
RUN java -Djarmode=tools -jar build/libs/*.jar extract --layers --destination extracted --application-filename app.jar

FROM eclipse-temurin:21-jre
# "오늘" 예보를 LocalDate.now() 로 정한다. 기본값인 UTC 로 두면 한국 시간 0~9시에 어제 예보가 나온다.
ENV TZ=Asia/Seoul
WORKDIR /app
# 업로드 폴더를 미리 만들어 소유자를 정해 둬야, 여기에 붙는 볼륨에도 일반 사용자가 쓸 수 있다.
RUN useradd --system --no-create-home app && install -d -o app -g app uploads
COPY --from=builder /workspace/extracted/dependencies/ ./
COPY --from=builder /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder /workspace/extracted/application/ ./
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
