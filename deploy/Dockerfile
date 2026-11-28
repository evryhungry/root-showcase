# openjdk 공식 이미지는 지원 종료로 Docker Hub에서 태그가 삭제됨(openjdk:17-jdk-slim: not found) → Temurin JRE 사용
FROM eclipse-temurin:17-jre

ARG JAR_FILE=app.jar

COPY ${JAR_FILE} app.jar

ENTRYPOINT ["java", "-jar", "/app.jar"]
