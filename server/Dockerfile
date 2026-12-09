# Image du serveur de synchro Ajimi (AJI-20).
# Construite à partir de la distribution déjà compilée, depuis la racine du dépôt :
#   ./gradlew :server:installDist
#   docker build -f server/Dockerfile -t ajimi-server .
# Le serveur écoute en HTTP sur le port 8080 du conteneur : mettre un reverse proxy TLS devant (AJI-37).
FROM eclipse-temurin:21-jre-alpine

RUN addgroup -S ajimi && adduser -S -G ajimi -H ajimi \
    && mkdir -p /data && chown ajimi:ajimi /data

COPY server/build/install/ajimi-server /opt/ajimi-server

USER ajimi
ENV AJIMI_DATA=/data \
    AJIMI_HOST=0.0.0.0 \
    AJIMI_PORT=8080
VOLUME ["/data"]
EXPOSE 8080
HEALTHCHECK --interval=1m --timeout=5s CMD wget -qO- http://127.0.0.1:8080/health || exit 1

ENTRYPOINT ["/opt/ajimi-server/bin/ajimi-server"]
CMD ["serve"]
