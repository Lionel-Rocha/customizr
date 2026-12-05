# API + site juntos, pro Railway (ou qualquer lugar com Docker). O site fica em /app/ e a API no mesmo endereco.
# Variaveis no servidor: SPRING_DATASOURCE_URL, PGUSER, PGPASSWORD, JWT_SECRET e ADMIN_USERS (ver .env.example).

# 1) Site (Angular)
FROM node:24 AS site
WORKDIR /front
COPY front/package.json front/package-lock.json ./
RUN npm ci
COPY front/ ./
RUN npx ng build --base-href /app/

# 2) API (Spring Boot), com o site dentro
FROM maven:3.10-eclipse-temurin-27 AS api
WORKDIR /api
COPY pom.xml ./
RUN mvn -B -ntp -q dependency:go-offline
COPY src ./src
COPY --from=site /front/dist/customizr-web/browser ./src/main/resources/static/app
RUN mvn -B -ntp -DskipTests package

# 3) So o que roda
FROM eclipse-temurin:27-jre
WORKDIR /srv
COPY --from=api /api/target/*.jar /srv/customizr.jar
EXPOSE 8080
CMD ["java", "-XX:MaxRAMPercentage=75", "-jar", "/srv/customizr.jar"]
