# Imagen del frontend web (RNF #3): servidor estático de Node sin dependencias de npm.
# Node 26 es la versión LTS vigente (la 20 llegó a su fin de vida).
FROM node:26-alpine
WORKDIR /app
COPY server.mjs .
COPY public ./public
# Dentro del contenedor hay que escuchar en todas las interfaces; qué se publica en el equipo
# anfitrión lo decide Docker (ver BIND_ADDRESS en microservicios/.env.example)
ENV PORT=5173 HOST=0.0.0.0 NODE_ENV=production
EXPOSE 5173
USER node
# El sistema de archivos puede montarse en solo lectura: el servidor no escribe en disco
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT}/" || exit 1
CMD ["node", "server.mjs"]
