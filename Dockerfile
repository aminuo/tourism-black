FROM maven:3.9-eclipse-temurin-17 AS build
ENV MAVEN_OPTS="-Xmx512m"
WORKDIR /src
COPY settings.xml .
COPY pom.xml .
RUN mvn -s settings.xml -q dependency:go-offline
COPY src ./src
RUN mvn -s settings.xml -q package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
EXPOSE 8081
ENV SPRING_DATASOURCE_URL=jdbc:sqlite:/app/data/tourism.db
CMD ["java","-jar","/app/app.jar"]
