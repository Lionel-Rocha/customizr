# Servidor 24h do Customizr (a ponte + as mesas que moram nela), pro Railway ou qualquer lugar com Docker.
# No Railway: Root Directory = mesa-pc/vtt-client e a variavel RAILWAY_DOCKERFILE_PATH = nuvem/Dockerfile.
# Variaveis: PONTE_CHAVE (chave dos mestres, 16+ letras; obrigatoria) e, se quiser, PONTE_LIMITE_GB.
# Volume montado em /dados (as mesas, as imagens e o estado ficam la). Leia nuvem/LEIA-ME.md.

# 1) Compila (perfil "publico": sem o conteudo dos livros, sem o baixador do 5etools)
FROM maven:3.10-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml ./
RUN mvn -B -ntp -q -Ppublico dependency:go-offline
COPY src ./src
RUN mvn -B -ntp -q -Ppublico -DskipTests package

# 2) So o que roda
FROM eclipse-temurin:27-jre
WORKDIR /srv
COPY --from=build /src/target/customizr.jar /srv/customizr.jar
COPY --from=build /src/target/lib /srv/lib
ENV NUVEM_DADOS=/dados
EXPOSE 55070
CMD ["java", "-Djava.awt.headless=true", "-XX:MaxRAMPercentage=70", "-cp", "/srv/customizr.jar:/srv/lib/*", "com.vttcaseiro.relay.NuvemServer"]
