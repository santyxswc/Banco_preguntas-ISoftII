# Frontend web — Banco de Preguntas Saber Pro

Aplicación web de una sola página (HTML, CSS y JavaScript sin framework ni paso de compilación).
Está **separada del backend**: es un proceso propio (puerto 5173) y solo se comunica con el
**API Gateway** (`http://localhost:8080/api/v1`) mediante la API REST en JSON. Nunca llama
directamente a un microservicio.

## Ejecutar

Requiere Node.js 22 o superior (no necesita `npm install`); la imagen Docker usa Node 26 LTS.

```powershell
cd frontend
node server.mjs
# abrir http://localhost:5173
```

`microservicios/start-all.ps1` también lo inicia junto con el backend.

La URL del gateway se cambia en `public/config.js` o, sin tocar archivos, con la variable
`API_BASE` (`API_BASE=http://localhost:8088/api/v1 node server.mjs`); así lo hace la imagen Docker.

Con Docker Compose el frontend ya viene incluido: `docker compose up -d --build` en `microservicios/`.

Por defecto el servidor solo escucha en `127.0.0.1`. Para aceptar conexiones de otros equipos hay que
pedirlo de forma explícita con `HOST=0.0.0.0 node server.mjs` (la imagen Docker ya lo define, y qué
se publica en el equipo lo decide `BIND_ADDRESS` en `microservicios/.env.example`).

## Seguridad del servidor

`server.mjs` añade a todas las respuestas estas cabeceras:

| Cabecera | Valor |
|---|---|
| `Content-Security-Policy` | `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self' <origen del gateway>; form-action 'self'; base-uri 'none'; frame-ancestors 'none'` |
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `no-referrer` |
| `Permissions-Policy` | cámara, micrófono, geolocalización, sensores, pagos y USB desactivados |
| `Cross-Origin-Opener-Policy` / `Cross-Origin-Resource-Policy` | `same-origin` |

El origen del gateway de `connect-src` sale de `API_BASE` (o de `public/config.js` si la variable no
está definida). La política no lleva `'unsafe-inline'`: no se pueden añadir scripts en línea,
manejadores `onclick` ni atributos `style` (los colores de estado van en `data-c` y `app.js` los
aplica con el CSSOM).

Además solo acepta `GET` y `HEAD` (405 al resto), responde 400 a una URL mal formada (`GET /%`) o con
bytes nulos, 403 a los intentos de salir de `public/` y ninguna excepción termina el proceso.

Pruebas automáticas del servidor (sin dependencias; también corren en el CI):

```bash
node --test frontend/pruebas/
```

## Sesión (JWT con Keycloak)

El inicio de sesión envía usuario y contraseña a `POST /api/v1/auth/token` (el gateway lo reenvía
a Keycloak). El frontend guarda el `access_token` y el `refresh_token` en `sessionStorage`, envía
`Authorization: Bearer <JWT>` en cada petición, renueva el token antes de que venza y al salir
llama a `/api/v1/auth/logout`. Los usuarios y roles se administran en Keycloak (por Postman).

## Pantallas por rol

| Rol | Usuario de prueba | Pantallas | HU |
|---|---|---|---|
| Autor | `autor1` / `autor123` | Crear y editar pregunta con todos los campos DCE · Mis preguntas con filtros, paginación y estados con color · Enviar a revisión (asíncrono) · **Historial de revisiones por ronda** · **Crear versión mejorada** de una pregunta rechazada | HU-01, HU-02, HU-03, HU-06 |
| Administrador | `admin` / `admin123` | **Resumen del banco** (gráfica circular de preguntas por estado, se actualiza sola) · Preguntas pendientes · Asignar 1 a 3 revisores (envía correo) · Todas las preguntas | HU-04 |
| Revisor | `revisor1` / `revisor123` | Preguntas asignadas paginadas · Aprobar o rechazar con observaciones | HU-05 |
| Todos | — | Notificaciones recibidas (correo enviado por notification-service) | HU-04, HU-05, HU-06 |

La pestaña **Resumen** del administrador:

![Resumen del banco para el administrador](../arquitectura/diagramas/frontend-resumen-admin.png)

## Archivos

| Archivo | Responsabilidad |
|---|---|
| `server.mjs` | Servidor estático mínimo con módulos nativos de Node; genera `config.js` si se define `API_BASE` |
| `Dockerfile` | Imagen del frontend (Node 26 LTS Alpine, usuario sin privilegios, con `HEALTHCHECK`) |
| `pruebas/servidor.test.mjs` | Pruebas del servidor estático con `node --test` |
| `public/config.js` | URL base del API Gateway y cliente de Keycloak |
| `public/api.js` | Cliente REST: un método por endpoint del gateway; maneja el JWT y su renovación |
| `public/app.js` | Vistas, eventos y estado de la sesión |
| `public/styles.css` | Estilos, colores de estado, modo oscuro y diseño adaptable |

## Prueba de extremo a extremo con clics

`pruebas-e2e/flujo.mjs` abre Chromium y recorre con clics reales el flujo HU-01 a HU-06 con los cuatro
roles, guardando capturas. No usa dependencias de npm (Node 22+ y Chromium):

```bash
node pruebas-e2e/flujo.mjs /tmp/capturas /tmp/perfil-chromium
```
