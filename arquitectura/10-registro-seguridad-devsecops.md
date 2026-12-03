# Registro de seguridad y canal DevSecOps (Corte 3)

> Este documento deja constancia de **qué se blindó**, **dónde está la evidencia en el código**,
> **qué se midió** y **qué queda pendiente**. Complementa a
> [`08-seguridad-keycloak-jwt.md`](08-seguridad-keycloak-jwt.md) (diseño del JWT) y a
> [`09-docker-compose.md`](09-docker-compose.md) (despliegue). La política de reporte está en
> [`../SECURITY.md`](../SECURITY.md).

Línea base tomada el 2026-12-02 sobre el commit `9be23d8` de `main`. Cada control se verificó
leyendo el código; los marcados con **[vivo]** además se probaron contra el stack de Docker Compose
en ejecución.

## 1. Modelo de seguridad en una frase

La autenticación y la autorización por rol ocurren **solo en el API Gateway**. Los seis
microservicios no tienen Spring Security: confían en las cabeceras `X-User-*` que escribe el gateway
y quedan aislados porque no publican puertos fuera de la red de Docker.

Esta decisión concentra la seguridad en un punto (más fácil de probar y de auditar) a cambio de una
dependencia fuerte del aislamiento de red, que se registra como riesgo R4.

## 2. DevSecOps: seguridad en cada etapa del ciclo

**Tabla 1.** Controles automáticos por etapa. Elaboración propia.

| Etapa | Control | Herramienta | Dónde está |
|---|---|---|---|
| Código | Bloqueo de secretos antes de que entren al repositorio | GitHub secret scanning + push protection | Configuración del repositorio |
| Código | Responsables de revisión de las rutas sensibles | `CODEOWNERS` | `.github/CODEOWNERS` |
| Pull request | Análisis estático (SAST) de Java, JavaScript y los propios flujos | CodeQL, consultas `security-extended` | `.github/workflows/seguridad.yml`, trabajo `codeql` |
| Pull request | Secretos en todo el historial de git | Gitleaks | trabajo `secretos`; excepciones en `.gitleaks.toml` |
| Pull request | Dependencias nuevas con vulnerabilidad alta o crítica bloquean el PR | Dependency Review | trabajo `dependencias-pr` |
| Pull request | Dependencias (SCA) y configuración de Dockerfile y Compose (IaC) | Trivy `fs` | trabajo `trivy` |
| Construcción | Vulnerabilidades del sistema operativo y librerías de las imágenes | Trivy `image` | trabajo `imagenes` (gateway y frontend) |
| Pruebas | 33 pruebas automáticas de 401, 403, roles y autorización por dato | JUnit en `mvn test` | `.github/workflows/pruebas.yml`, trabajo `microservicios` |
| Operación | Alertas apenas se publica una vulnerabilidad en una dependencia | Dependabot alerts + security updates | Configuración del repositorio |
| Operación | Actualización semanal de Maven, Docker, Compose y acciones | Dependabot version updates | `.github/dependabot.yml` |
| Operación | Reanálisis semanal aunque no haya cambios | `schedule` del flujo `Seguridad` | `seguridad.yml` (lunes 06:17 UTC) |
| Respuesta | Canal privado para reportar vulnerabilidades | Private vulnerability reporting | `SECURITY.md` |

Los resultados de CodeQL y Trivy se publican en **Security → Code scanning**; los de Dependabot, en
**Security → Dependabot**.

### 2.1 Endurecimiento de los propios flujos de CI

| Medida | Motivo | Evidencia |
|---|---|---|
| `permissions: contents: read` por defecto; `security-events: write` solo en los trabajos que publican resultados | Mínimo privilegio del `GITHUB_TOKEN` | `pruebas.yml`, `seguridad.yml` |
| Acciones fijadas por **SHA de commit**, con la versión en comentario | Una etiqueta se puede mover; un SHA no. Evita ataques a la cadena de suministro | Todos los `uses:` |
| `persist-credentials: false` en cada `checkout` | El token no queda en `.git/config` mientras corre código del PR | Todos los `checkout` |
| Sin `pull_request_target` ni expresiones `${{ github.event.* }}` dentro de `run` | Evita inyección de comandos desde títulos o ramas de un PR | Ambos flujos |
| Dependabot actualiza los SHA de las acciones | Fijar por SHA sin actualizar dejaría las acciones obsoletas | `dependabot.yml`, ecosistema `github-actions` |

### 2.2 Configuración activada en el repositorio de GitHub

| Función | Estado |
|---|---|
| Secret scanning | Activo |
| Push protection (rechaza un push que contenga un secreto) | Activo |
| Dependabot alerts | Activado el 2026-12-02 |
| Dependabot security updates | Activado el 2026-12-02 |
| Private vulnerability reporting | Activado el 2026-12-02 |
| Permisos por defecto de los flujos | Solo lectura |
| Política de seguridad (`SECURITY.md`) | Publicada |

## 3. Qué se blindó en la aplicación

### 3.1 Autenticación

**Tabla 2.** Controles de autenticación. Elaboración propia.

| Control | Qué protege | Evidencia |
|---|---|---|
| Keycloak 26.8.1 como proveedor de identidad externo | Las credenciales salen de los microservicios | `microservicios/docker-compose.yml:83-85` |
| Ningún microservicio guarda contraseñas | Fuga de credenciales desde `user_db` | `user-service/.../db/migration/V3__credenciales_en_keycloak.sql:3` |
| Gateway como Resource Server OAuth2 | Toda la API | `api-gateway/.../security/SecurityConfig.java:77-80` |
| Firma verificada con las llaves públicas del realm (JWKS) | Tokens falsificados o alterados | `api-gateway/src/main/resources/application.yml:27` |
| Emisor (`iss`) fijado | Tokens de otro realm o servidor | `application.yml:28`; `docker-compose.yml:94` |
| Expiración (`exp`) | Tokens vencidos | Validador por defecto de Spring Security |
| Token de acceso de 15 minutos, con renovación y cierre de sesión | Ventana de uso de un token robado | `keycloak/realm-banco-preguntas.json:12`; `frontend/public/api.js:47-58,114-125` |
| Bloqueo por fuerza bruta a los 10 intentos fallidos | Adivinar contraseñas | `realm-banco-preguntas.json:10-11` |
| HTTP Basic y formulario de login deshabilitados | Superficie de autenticación | `SecurityConfig.java:55-56` |
| 401 uniforme en JSON, sin detalles internos | Fuga de información | `SecurityConfig.java:99-102` |

**[vivo]** El token emitido sale con `alg=RS256`, el emisor esperado y 900 s de vida; sin token la
API responde 401.

### 3.2 Autorización

Roles: `ADMINISTRADOR`, `AUTOR`, `REVISOR`, `DOCENTE`, `ESTUDIANTE`. Se leen de
`realm_access.roles` y se filtran contra el enumerado, descartando los roles técnicos de Keycloak
(`KeycloakIdentity.java:38-49`).

**Tabla 3.** Reglas por rol en el gateway (`SecurityConfig.java:57-76`). Elaboración propia.

| Ruta | Método | Requisito |
|---|---|---|
| `/api/v1/auth/**`, Swagger, `/actuator/health`, `/actuator/info` | todos | público |
| `/api/v1/preguntas`, `/preguntas/*`, `/preguntas/*/submit-review` | POST, PUT | AUTOR |
| `/api/v1/asignaciones/**` | todos | ADMINISTRADOR |
| `/api/v1/usuarios/me` | GET | autenticado |
| `/api/v1/usuarios/**` | todos | ADMINISTRADOR |
| `/api/v1/ciclo-vida/**` | POST | ADMINISTRADOR |
| `/actuator/**` (resto) | todos | ADMINISTRADOR |
| `/api/v1/revisiones/asignadas`, `/revisiones/evaluar` | GET, POST | REVISOR |
| cualquier otra | todos | autenticado |

**Tabla 4.** Autorización por dato en los servicios. Elaboración propia.

| Recurso | Regla | Evidencia |
|---|---|---|
| Listado de preguntas | Quien no es administrador solo ve las propias | `shared-contracts/.../security/RequestIdentity.java:52-54` |
| Editar y enviar a revisión | Solo el autor de la pregunta | `question-service/.../QuestionAuthoringFacade.java:75-83,102-105` |
| Evaluar | La identidad del gateway prevalece sobre el `reviewerId` del cuerpo; 403 sin asignación | `review-service/.../RevisionController.java:62`; `ReviewService.java:106` |
| Historial de revisiones | Autor, revisor participante o administrador | `ReviewService.java:159-163` |
| Asignar revisores | El revisor debe tener rol REVISOR y no ser el autor | `ReviewService.java:181-184` |
| Notificaciones | Destinatario o administrador | `notification-service/.../NotificationController.java:42-45,60-62` |

### 3.3 Gateway

| Control | Qué protege | Evidencia |
|---|---|---|
| **Anti-falsificación de identidad:** se borran las cabeceras `X-User-*` que envíe el cliente y se escriben las del token | Suplantar a otro usuario o rol | `IdentityPropagationFilter.java:60-80` |
| Fallo cerrado: si no se puede resolver el perfil, responde 503 y no enruta | Peticiones sin identidad hacia los servicios | `IdentityPropagationFilter.java:81-88` |
| `/internal/**` y la API heredada `/reviews/**` no tienen ruta | Endpoints internos inalcanzables desde fuera | `application.yml:41-122` |
| Actuator: solo `health` e `info` son públicos; `gateway` exige ADMINISTRADOR | Ver o alterar rutas | `SecurityConfig.java:61,71` |
| CSRF deshabilitado de forma deliberada | API con Bearer y sin cookies: no aplica | `SecurityConfig.java:53` |
| Cabeceras `no-store`, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` | Caché, sniffing y clickjacking | Valores por defecto de Spring Security **[vivo]** |

**[vivo]** Con token de estudiante y las cabeceras `X-User-Id: 1` y `X-User-Roles: ADMINISTRADOR`
añadidas a mano, el gateway devolvió el perfil del estudiante y 403 en `/notificaciones`.
`/actuator/gateway/routes` respondió 401 sin token y 403 con estudiante.

### 3.4 Contenedores y red

| Control | Evidencia |
|---|---|
| Construcción multi-etapa: se compila con Maven + JDK y se ejecuta solo con JRE Alpine | `microservicios/Dockerfile:11,42` |
| Usuario sin privilegios (`app` y `node`). **[vivo]** `id` dentro del gateway devuelve `uid=100(app)` | `microservicios/Dockerfile:44,47`; `frontend/Dockerfile:8` |
| Límite de memoria de 512 MB en los siete servicios Java | `docker-compose.yml:25-28` |
| Los 6 microservicios y las 5 bases de datos **no publican puertos** | `docker-compose.yml:65-347` |
| Una base de datos por servicio, con volumen propio | `docker-compose.yml:417-423` |
| Healthchecks y arranque ordenado con `service_healthy` | `docker-compose.yml` |
| El contexto de construcción excluye `.git`, `.env` y el realm | `microservicios/.dockerignore:1-15` |
| El realm se monta en solo lectura | `docker-compose.yml:101` |
| Sin secretos en `ARG` ni `ENV` de los Dockerfile | Ambos Dockerfile |

### 3.5 Datos, entrada y errores

| Control | Evidencia |
|---|---|
| Acceso a datos con Spring Data JPA y Specifications, sin SQL concatenado | `question-service/.../QuestionSpecifications.java` |
| Esquema versionado con Flyway y `ddl-auto=validate` en user, question y lifecycle | `question-service/.../application.properties:18` |
| Validación estructural de preguntas y de transiciones de estado | `QuestionAuthoringFacade.java:141-147`; `LifecycleController.java:85-109` |
| Errores sin traza de pila. **[vivo]** un JSON malformado devuelve solo `timestamp/status/error/path` | Valores por defecto de Spring Boot |
| Consola H2 no habilitada; en Docker se usa PostgreSQL | `user-service/pom.xml:41-43` |
| Auto-registro y recuperación de contraseña cerrados en Keycloak | `realm-banco-preguntas.json:6,9` |

### 3.6 Frontend

| Control | Evidencia |
|---|---|
| Token en `sessionStorage` (se borra al cerrar la pestaña) y enviado como `Bearer`, sin cookies | `frontend/public/api.js:10-19,79` |
| Función `esc()` que escapa `& < > " '` en todo el texto que viene de la API; `textContent` para avisos | `frontend/public/app.js:8,16` |
| Un 401 borra la sesión local | `api.js:93-96` |
| Protección contra salto de directorio en el servidor estático | `frontend/server.mjs:36-40` |
| Sin dependencias de npm: no hay cadena de suministro de terceros en el frontend | `frontend/Dockerfile` |

Ocultar pestañas según el rol es solo experiencia de usuario: la autorización real está en el gateway.

### 3.7 Mensajería

| Control | Evidencia |
|---|---|
| Colas y exchanges durables | `RabbitMQConfig.java` de lifecycle, notification y review |
| Cola de mensajes muertos (`banco.dlx`) para los tres eventos | `notification-service/.../RabbitMQConfig.java:38-46,77-80` |
| Tres reintentos con espera exponencial, sin reencolar | `notification-service/.../application.properties:8-13` |
| Registro de eventos ya procesados (idempotencia) | `notification-service/.../ProcessedEventRegistry.java:11-21` |

## 4. Pruebas de seguridad

**Tabla 5.** Pruebas automáticas que corren en cada pull request. Elaboración propia.

| Clase | Pruebas | Qué verifica |
|---|---|---|
| `GatewaySecurityTest` | 7 | 401 sin token o con token inválido, rutas públicas y 403 por rol en cada grupo de rutas |
| `IdentityPropagationFilterTest` | 5 | Identidad propagada, cabeceras falsificadas descartadas y 503 sin perfil |
| `KeycloakIdentityTest` | 3 | Lectura de claims y filtrado de roles |
| `RequestIdentityTest` | 4 | El autor solo ve lo propio; el administrador ve todo |
| `NotificationControllerTest` | 2 | Cada usuario lee solo sus notificaciones |
| `GatewayRoutesTest` | 1 | El inicio de sesión se enruta a Keycloak |
| Otras (`QuestionAuthoringFacadeTest`, `RevisionControllerTest`, `ReviewServiceTest`, `UserControllerTest`) | 11 | Editar o enviar una pregunta ajena, evaluar sin asignación, historial ajeno, sincronización de perfil |
| **Total** | **33** | |

Pruebas manuales:

- **Postman**, carpeta «2. Seguridad» de
  [`banco-preguntas-corte3.postman_collection.json`](../microservicios/banco-preguntas-corte3.postman_collection.json):
  sin token → 401, token alterado → 401, revisor crea pregunta → 403, autor asigna revisores → 403,
  estudiante lista usuarios → 403, autor evalúa → 403 y cabeceras `X-User-*` falsificadas ignoradas.
- **E2E** (`frontend/pruebas-e2e/flujo.mjs`): inicio de sesión incorrecto y con los cuatro roles.

Límite conocido: las pruebas del gateway usan un JWT simulado, así que comprueban las reglas de ruta
pero no la firma real contra Keycloak; eso se cubre con la colección de Postman sobre el stack real.

## 5. Línea base medida (2026-12-02)

**Tabla 6.** Resultado de las herramientas sobre `main`. Elaboración propia.

| Qué se midió | Herramienta | Resultado |
|---|---|---|
| Secretos en los 94 commits del historial | Gitleaks 8.30.1 | 2 hallazgos, ambos falsos positivos (ver abajo). **Ningún secreto real** |
| Secretos en el árbol de trabajo | Trivy 0.75.0 | 0 |
| Llaves privadas, tokens de GitHub o nube y JWT en `git log -p --all` | Expresiones regulares | 0 coincidencias |
| Archivos que no deberían estar versionados (`.env`, bases, llaves) | `git ls-files` (437 archivos) | Ninguno |
| Dependencias Maven (158 paquetes en 11 `pom.xml`) | Trivy 0.75.0 | **15 críticas, 67 altas**, 81 medias, 20 bajas |
| Dockerfile | Trivy config + hadolint 2.15.1 | Solo avisos bajos: falta `HEALTHCHECK` en la imagen (Compose sí lo define para los servicios Java) |
| Imagen `api-gateway` (paquetes de Alpine) | Trivy | 0 críticas, 10 altas, todas con arreglo al reconstruir |
| Imagen `frontend` (paquetes de Alpine) | Trivy | 0 críticas, 14 altas, todas con arreglo al reconstruir |

Falsos positivos de Gitleaks, declarados en `.gitleaks.toml`:

| Hallazgo | Por qué no es un secreto |
|---|---|
| `microservicios/docker-compose.yml`, `KC_DB_URL` | Es la URL JDBC `keycloak-db:5432/keycloak`, no una clave |
| `UserDomainTest.java` (commit `8d292e5`) | Constante de una prueba unitaria, ya retirada del código |

Con esas dos excepciones Gitleaks termina en «no leaks found» sobre todo el historial.

### 5.1 El hallazgo principal: dependencias sin soporte

Las 15 vulnerabilidades críticas vienen de la línea de **Spring Boot 3.3.4** (y Spring Cloud
2023.0.3), que ya no recibe parches gratuitos. Los paquetes afectados son Tomcat embebido 10.1.30,
Spring MVC y WebFlux 6.1.13, Spring Security Web 6.3.3, Netty 4.1.113 y Bouncy Castle 1.78.

Lo que se puede afirmar con honestidad:

- La explotabilidad real no se evaluó. Varias dependen de funciones que el proyecto no usa
  (autenticación DIGEST o FORM de Tomcat, cifrado GOST).
- Subir parches dentro de 3.3.x no las cierra todas: hay que migrar a una línea con soporte.
- Antes de este trabajo **nadie lo sabía**: no había análisis de dependencias. Ahora Trivy y
  Dependabot lo reportan en cada PR y cada semana, y Dependabot propone la actualización.

La migración queda como primera tarea del plan (sección 7).

### 5.2 Primera ejecución del canal en `main` (2026-12-03)

El flujo `Seguridad` corrió en verde sobre `main` tras fusionar el PR #25 y publicó sus hallazgos en
**Security → Code scanning**. Las cifras de Trivy difieren de la tabla 6 porque GitHub cuenta una
alerta por archivo y regla e incluye las imágenes; la fuente vigente es siempre la pestaña Security.

| Herramienta | Alertas abiertas |
|---|---|
| CodeQL | 11 (6 altas, 5 medias) |
| Trivy (dependencias, configuración e imágenes) | 6 críticas, 101 altas, 112 medias, 62 bajas |

**Tabla 6b.** Alertas de CodeQL y su valoración inicial. Elaboración propia.

| Regla | Dónde | Valoración |
|---|---|---|
| `java/spring-disabled-csrf-protection` (2) | `api-gateway/.../SecurityConfig.java:52-53` | Decisión deliberada: API con Bearer y sin cookies (sección 3.3). Se descarta con justificación |
| `java/user-controlled-bypass` | `question-service/.../QuestionSpecifications.java:21` | Por revisar junto con R1 y R2 |
| `java/tainted-arithmetic` (3) | `question-service/.../PageResult.java:13`, monolito y un repositorio de pruebas | Paginación sin tope: confirma R17 |
| `java/log-injection` (3) | `QuestionAuthoringFacade.java:144`, `LifecycleClient.java:58` y el monolito | Datos del usuario escritos en el registro sin limpiar: pendiente |
| `java/insecure-smtp-ssl` | Monolito, `EmailNotificacionService.java:106` | Código del corte 1, fuera de alcance |
| `js/bad-code-sanitization` | `frontend/pruebas-e2e/cdp.mjs:28` | Guion de pruebas, no se despliega |

Ninguna de estas alertas se conocía antes de activar el análisis.

## 6. Riesgos residuales

Lo que **no** está blindado, declarado de forma explícita. El entorno es académico y local; la última
columna dice si el riesgo es aceptable ahí.

**Tabla 7.** Riesgos residuales. Elaboración propia.

| # | Riesgo | Evidencia | Severidad | ¿Aceptable en local? |
|---|---|---|---|---|
| R1 | `GET /api/v1/preguntas/{id}` solo exige estar autenticado: un estudiante puede leer una pregunta con su respuesta correcta **[vivo]** | `SecurityConfig.java:76`; `QuestionController.java:125-127` | Alta | No: debe corregirse |
| R2 | Al crear una pregunta el `authorId` se toma del cuerpo, no de la identidad: un autor puede crear a nombre de otro | `QuestionController.java:58-59` | Media | Corrección pequeña pendiente |
| R3 | Observaciones de revisión, estado del ciclo de vida y validador abiertos a cualquier autenticado | `RevisionController.java:67-71`; `LifecycleController.java:37-65` | Media-baja | Sí |
| R4 | Los microservicios confían en `X-User-*` y tratan una petición sin identidad como interna. Con `docker-compose.debug.yml` quedan expuestos | `RequestIdentity.java:31-33`; `docker-compose.debug.yml:7-18` | Alta en modo depuración | Sí; el modo depuración nunca fuera del equipo |
| R5 | RabbitMQ publicado con `guest/guest`: quien alcance el equipo puede publicar comandos sin pasar por el gateway | `docker-compose.yml:38-39,49-53` | Media-alta | Sí en localhost |
| R6 | Consola de Keycloak con `admin/admin`, modo `start-dev` y `sslRequired: none` | `docker-compose.yml:85-99` | Alta fuera de localhost | Sí |
| R7 | Usuarios de demostración con contraseñas triviales y sin política de contraseñas | `realm-banco-preguntas.json:66-169` | Baja en demo | Sí, intencional |
| R8 | Sin TLS en ningún tramo | `docker-compose.yml:96` | Alta en producción | Sí en localhost |
| R9 | *Password grant* con cliente público. El PKCE declarado en el realm **no se usa** | `frontend/public/api.js:105`; `realm-banco-preguntas.json:59` | Media | Sí |
| R10 | CORS `*` por defecto en el gateway y en los servicios | `application.yml:37`; `.env.example:2` | Media-baja (no hay cookies) | Sí |
| R11 | Sin límite de peticiones (*rate limiting*) | `application.yml:30-33` | Media | Sí |
| R12 | No se valida la audiencia (`aud`) del token; hoy solo hay un cliente | `application.yml:22-28` | Baja | Sí |
| R13 | El frontend no envía CSP ni otras cabeceras de seguridad | `frontend/server.mjs:43,47` | Media-baja | Sí |
| R14 | El frontend se cae con una URL malformada (`GET /%`); Docker lo reinicia | `frontend/server.mjs:31` | Baja-media | Sí |
| R15 | Puertos publicados en `0.0.0.0` (visibles en la red local) | `docker-compose.yml:49-50,99,359,405` | Media en red compartida | Sí |
| R16 | Endurecimiento parcial de contenedores: sin `read_only`, `cap_drop` ni `no-new-privileges`; imágenes por etiqueta, no por digest | `docker-compose.yml` | Baja | Sí |
| R17 | Sin Bean Validation ni tope en el tamaño de página | `QuestionController.java:144-145` | Baja-media | Sí |
| R18 | Dependencias de una línea sin soporte (sección 5.1) | `microservicios/pom.xml:11,28` | Alta | Plan de migración |
| R19 | Monolito del corte 1: contraseñas en texto plano | `banco-preguntas/.../UsuarioImplRepository.java:52` | Media | Fuera de alcance, código histórico |
| R20 | Sin auditoría de accesos ni registro de los 401 y 403 | — | Media | Sí |

Dos precisiones para no afirmar de más en la sustentación:

- **PKCE no es un control vigente.** Está declarado en el realm, pero el frontend inicia sesión con
  *password grant*.
- **«El único camino a la API es el gateway»** es cierto para HTTP. RabbitMQ también publica su
  puerto y los consumidores ejecutan los comandos que reciben (R5).

## 7. Plan de mejora

| Prioridad | Acción | Cierra |
|---|---|---|
| 1 | Migrar a una línea de Spring Boot y Spring Cloud con soporte | R18 |
| 2 | Restringir el detalle de una pregunta por rol y dueño, y tomar el `authorId` de la identidad | R1, R2 |
| 3 | Publicar RabbitMQ, Keycloak y PostgreSQL solo en `127.0.0.1` y exigir las contraseñas por variable, sin valor por defecto | R5, R6, R15 |
| 4 | Fijar `FRONTEND_ORIGINS` al origen del frontend y añadir CSP en `server.mjs` | R10, R13 |
| 5 | Capturar el error de `decodeURIComponent` en el frontend | R14 |
| 6 | Proteger `main` con verificaciones obligatorias (`Pruebas` y `Seguridad`) | Canal |
| 7 | Authorization Code + PKCE, TLS y Keycloak en modo `start` para un despliegue real | R6, R8, R9 |

## 8. Relación con OWASP Top 10 (2021)

**Tabla 8.** Cobertura por categoría. Elaboración propia.

| Categoría | Controles | Cobertura |
|---|---|---|
| A01 Control de acceso | Reglas por rol, autorización por dato, anti-falsificación de cabeceras, servicios sin puertos | Buena, con los huecos R1 a R4 |
| A02 Fallos criptográficos | JWT RS256 con JWKS; contraseñas con hash en Keycloak | Parcial: sin TLS (R8) |
| A03 Inyección | JPA sin SQL concatenado; escape `esc()` en el frontend; CodeQL | Buena |
| A04 Diseño inseguro | Gateway como único punto de entrada, fallo cerrado, separación autor/revisor | Buena |
| A05 Configuración insegura | Contenedores sin root, Actuator restringido, errores sin traza; Trivy IaC | Parcial: credenciales por defecto y CORS abierto |
| A06 Componentes vulnerables | Trivy, Dependency Review y Dependabot | Detección completa; corrección pendiente (R18) |
| A07 Identificación y autenticación | Keycloak, bloqueo por fuerza bruta, token de 15 minutos | Parcial: contraseñas de demostración, sin MFA |
| A08 Integridad de software y datos | Acciones fijadas por SHA, mínimo privilegio en CI, Gitleaks, Flyway `validate` | Buena |
| A09 Registro y monitoreo | Registro de fallos de sincronización y transiciones | Débil (R20) |
| A10 SSRF | URL de destino fijas por configuración; ninguna entrada define una URL | Por diseño |

## 9. Cómo mostrarlo en la sustentación

1. **Security → Overview** del repositorio: política publicada, reporte privado, Dependabot y secret
   scanning activos.
2. **Actions → Seguridad**: los trabajos de CodeQL, Gitleaks, Trivy y revisión de dependencias en
   verde sobre un pull request.
3. **Security → Code scanning** y **Dependabot**: los hallazgos reales, incluida la deuda de
   Spring Boot.
4. Postman, carpeta «2. Seguridad»: los 401 y 403 en vivo y las cabeceras falsificadas ignoradas.
5. Este registro, secciones 6 y 7: qué falta y en qué orden se atiende.

Para repetir el análisis de secretos en local:

```bash
docker run --rm -v "$PWD":/repo zricethezav/gitleaks:latest git /repo --log-opts="--all" -c /repo/.gitleaks.toml
```
