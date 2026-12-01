# Ponte do Customizr em container (a pasta /dados guarda a conta de dados do mes):
#   docker build -t customizr-ponte .
#   docker run -d --restart unless-stopped -p 55070:55070 --env-file ponte.env -v customizr-ponte:/dados --name ponte customizr-ponte
# ponte.env (so voce le): PONTE_CHAVE=uma-chave-longa-e-aleatoria  e, em outra linha, PONTE_LIMITE_GB=400
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY customizr-ponte.jar .
ENV STATE_DIRECTORY=/dados
VOLUME /dados
EXPOSE 55070
CMD ["java", "-Xmx128m", "-jar", "customizr-ponte.jar", "55070"]
