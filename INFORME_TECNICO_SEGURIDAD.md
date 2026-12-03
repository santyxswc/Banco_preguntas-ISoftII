<div align="center">

# Informe Técnico de Seguridad — Banco de Preguntas Saber Pro

**Ingeniería de Software II (teoría y laboratorio)**

Auditoría, corrección y verificación de la seguridad del sistema con un enfoque DevSecOps: análisis automático en el canal de entrega, hallazgos registrados, correcciones con pruebas y verificación sobre el sistema en ejecución.

**Presentado por:**<br>
Yeferson Santiago Caicedo Orozco<br>
Iván Alexander López Lasso<br>
Adrián Camilo Araujo Urbano<br>
Carlos Arturo Bambague

**Profesores:**<br>
Paola Andrea Bedoya Toro<br>
Libardo Pantoja

Universidad del Cauca<br>
Facultad de Ingeniería Electrónica y Telecomunicaciones<br>
Programa de Ingeniería de Sistemas

Popayán, diciembre de 2026

</div>

> Informe del trabajo de seguridad realizado el 2 y 3 de diciembre de 2026 sobre la rama `main` del
> repositorio [`santyxswc/Banco_preguntas-ISoftII`](https://github.com/santyxswc/Banco_preguntas-ISoftII).
> Todas las cifras son resultados medidos por herramienta o por ejecución; donde algo no se pudo
> comprobar, se dice.

---

## Contenido

1. [Resumen ejecutivo](#1-resumen-ejecutivo)
2. [Alcance y metodología](#2-alcance-y-metodología)
3. [Canal DevSecOps implantado](#3-canal-devsecops-implantado)
4. [Línea base: estado antes de las correcciones](#4-línea-base-estado-antes-de-las-correcciones)
5. [Hallazgos y correcciones](#5-hallazgos-y-correcciones)
6. [Migración de dependencias](#6-migración-de-dependencias)
7. [Verificación sobre el sistema en ejecución](#7-verificación-sobre-el-sistema-en-ejecución)
8. [Resultados: antes y después](#8-resultados-antes-y-después)
9. [Trazabilidad en GitHub](#9-trazabilidad-en-github)
10. [Riesgo residual aceptado](#10-riesgo-residual-aceptado)
11. [Cómo reproducir las comprobaciones](#11-cómo-reproducir-las-comprobaciones)
12. [Conclusiones](#12-conclusiones)

---

## 1. Resumen ejecutivo

El tercer corte del proyecto se centró en la seguridad (Keycloak, JWT, autorización por rol y
contenedores). Este trabajo añadió lo que faltaba para que esa seguridad fuera **verificable y
continua**: un canal de entrega que analiza cada cambio, una auditoría del código contra lo que
decían los documentos, la corrección de lo encontrado y la comprobación de cada corrección sobre el
sistema en ejecución.

**Tabla 1.** Resultado global. Elaboración propia.

| Indicador | Antes | Después |
|---|---|---|
| Análisis de seguridad en el canal de entrega | Ninguno | 6 trabajos en cada pull request y cada semana |
| Vulnerabilidades críticas en dependencias (Trivy) | 15 | 0 |
| Vulnerabilidades altas en dependencias (Trivy) | 67 | 0 |
| Vulnerabilidades altas o críticas con arreglo en las imágenes propias | 24 | 0 |
| Secretos reales en el historial (Gitleaks, 94 commits) | 0 | 0 |
| Hallazgos de autorización explotables | 3 | 0 |
| Alertas de CodeQL abiertas | 11 | 0 (3 corregidas en el código y 8 valoradas y descartadas con justificación) |
| Alertas abiertas en *Security → Code scanning* (primera ejecución del canal) | 292 | 0 |
| Pruebas automáticas de los microservicios | 160 | 230 |
| Pruebas automáticas del frontend | 0 | 10 |
| Spring Boot | 3.3.4, sin soporte | 4.1.3, con soporte hasta julio de 2027 |

Los dos hallazgos más graves eran:

- **Cualquier usuario autenticado, incluido un estudiante, podía leer una pregunta con su respuesta
  correcta** pidiéndola por su identificador. En un banco de examen es una fuga del activo principal.
- **El sistema corría sobre una línea de Spring Boot sin soporte**, con 15 vulnerabilidades críticas
  conocidas que nadie había medido.

Ambos están corregidos, con pruebas automáticas y verificados en ejecución. Lo que queda como riesgo
aceptado es propio de un entorno académico local (credenciales de demostración, sin TLS) y está
declarado en la sección 10.

## 2. Alcance y metodología

### 2.1 Alcance

| Dentro | Fuera |
|---|---|
| API Gateway y los seis microservicios (`microservicios/`) | Monolito del corte 1 (`banco-preguntas/`): solo se actualizaron sus dependencias |
| Frontend web (`frontend/`) | Vulnerabilidades internas de Keycloak, RabbitMQ y PostgreSQL |
| Realm de Keycloak, Dockerfile y Docker Compose | Pruebas de carga y de denegación de servicio |
| Flujos de GitHub Actions y configuración del repositorio | |

### 2.2 Metodología

El trabajo siguió el ciclo DevSecOps: la seguridad se integra en cada etapa en lugar de revisarse al
final.

**Tabla 2.** Etapas del trabajo. Elaboración propia.

| Etapa | Qué se hizo | Evidencia |
|---|---|---|
| 1. Instrumentar | Flujo `Seguridad` en GitHub Actions, Dependabot, política de seguridad y ajustes del repositorio | PR #25 |
| 2. Medir | Inventario de controles leyendo el código, escaneo de secretos, dependencias, imágenes y configuración | [`arquitectura/10-registro-seguridad-devsecops.md`](arquitectura/10-registro-seguridad-devsecops.md) |
| 3. Registrar | Un issue por hallazgo, con etiqueta `seguridad`, severidad, categoría OWASP y CWE | Issues #27 a #35 |
| 4. Corregir | Una rama por frente, con pruebas que fallan sin el arreglo | PR #36, #37, #38 y #39 |
| 5. Verificar | Canal en verde, nueva medición con las herramientas y comprobación sobre el stack en ejecución | Secciones 7 y 8 |
| 6. Documentar | Este informe y la actualización del registro | — |

### 2.3 Herramientas

| Herramienta | Versión | Uso |
|---|---|---|
| CodeQL | acción v4.39.5, consultas `security-extended` | Análisis estático de Java, JavaScript y los flujos de Actions |
| Trivy | 0.75.0 en local; 0.77.0 en el canal | Dependencias, Dockerfile, Compose e imágenes |
| Gitleaks | 8.30.1 en local; 8.24.3 en el canal | Secretos en el historial |
| hadolint | 2.15.1 | Revisión de los Dockerfile |
| Dependency Review | acción v5.0.1 | Dependencias nuevas de cada pull request |
| Dependabot | — | Alertas y actualizaciones semanales |
| JUnit 5, MockMvc, WebTestClient, `node --test` | — | Pruebas automáticas de cada corrección |
| `curl` contra Docker Compose | — | Verificación en ejecución |

Las severidades de los hallazgos de herramienta son las que reporta la herramienta. Las de los
hallazgos de revisión manual son criterio del equipo, guiado por OWASP Top 10 (2021).

## 3. Canal DevSecOps implantado

### 3.1 Flujo `Seguridad`

Archivo [`.github/workflows/seguridad.yml`](.github/workflows/seguridad.yml). Se ejecuta en cada
pull request, en cada push a `main`, todos los lunes y a petición.

**Tabla 3.** Trabajos del flujo `Seguridad`. Elaboración propia.

| Trabajo | Tipo de análisis | Qué detecta | ¿Bloquea? |
|---|---|---|---|
| `SAST · CodeQL` (Java, JavaScript, Actions) | Estático | Inyección, control de acceso, criptografía débil, flujos de CI inseguros | Publica alertas |
| `Secretos · Gitleaks` | Secretos | Claves y tokens en los commits del PR; en `main` y cada semana, todo el historial | Sí |
| `SCA · Revisión de dependencias del PR` | Composición | Dependencias nuevas con vulnerabilidad alta o crítica | Sí |
| `SCA + IaC · Trivy` | Composición y configuración | Dependencias Maven, Dockerfile y Compose | Publica alertas |
| `Contenedores · Trivy` (gateway y frontend) | Imagen | Paquetes del sistema y librerías de la imagen construida | Publica alertas |

Los resultados quedan en **Security → Code scanning**, con historial: cada alerta registra cuándo
apareció y en qué commit se corrigió.

### 3.2 Endurecimiento del propio canal

| Medida | Riesgo que evita |
|---|---|
| `permissions: contents: read` por defecto; `security-events: write` solo donde se publican resultados | Un trabajo comprometido no puede escribir en el repositorio |
| Acciones fijadas por SHA de commit, con la versión en comentario | Que alguien mueva una etiqueta y cambie el código que se ejecuta |
| `persist-credentials: false` en cada `checkout` | Que el token quede accesible para el código del PR |
| Sin `pull_request_target` ni expresiones de evento dentro de `run` | Inyección de comandos desde el título o la rama de un PR |
| Dependabot actualiza los SHA de las acciones | Que fijar por SHA deje las acciones obsoletas |
| Las dependencias de Maven se descargan antes de las pruebas, con reintentos | Que un límite transitorio de Maven Central (HTTP 429) haga fallar el canal sin que el código tenga la culpa |
| La construcción de la imagen (`microservicios/Dockerfile`) reintenta la descarga y el empaquetado, y falla si se agotan los intentos | El mismo límite dentro de `docker build`, sin ocultar un error real |

### 3.3 Dependabot

[`.github/dependabot.yml`](.github/dependabot.yml): revisión semanal de Maven (tres proyectos),
Docker, Docker Compose y GitHub Actions, agrupada por ecosistema para no saturar de pull requests.

### 3.4 Configuración del repositorio

| Función | Estado |
|---|---|
| Secret scanning y protección de push | Activos |
| Alertas de Dependabot y actualizaciones de seguridad | Activadas el 2026-12-02 |
| Reporte privado de vulnerabilidades | Activado el 2026-12-02 |
| Política de seguridad ([`SECURITY.md`](SECURITY.md)) | Publicada |
| Responsables de revisión (`CODEOWNERS`) | Definidos para las rutas sensibles |
| Etiquetas `seguridad`, `devsecops` y de severidad | Creadas |
| Protección de `main` con verificaciones obligatorias | **Pendiente** (issue #35) |

## 4. Línea base: estado antes de las correcciones

Medición del 2026-12-02 sobre el commit `9be23d8`.

**Tabla 4.** Línea base. Elaboración propia.

| Qué se midió | Herramienta | Resultado |
|---|---|---|
| Secretos en los 94 commits | Gitleaks | 2 hallazgos, ambos falsos positivos. Ningún secreto real |
| Llaves privadas, tokens y JWT en `git log -p --all` | Expresiones regulares | 0 |
| Archivos que no deberían versionarse | `git ls-files` (437 archivos) | Ninguno |
| Dependencias Maven (158 paquetes) | Trivy | 15 críticas, 67 altas, 81 medias, 20 bajas |
| Imagen `api-gateway` | Trivy | 10 altas con arreglo disponible |
| Imagen `frontend` | Trivy | 14 altas con arreglo disponible |
| Código Java y JavaScript | CodeQL | 11 alertas (6 altas, 5 medias) |
| Controles frente a la documentación | Revisión del código | 26 riesgos residuales; el más grave, la lectura de preguntas por id |

La revisión también encontró dos afirmaciones de la documentación que el código no cumplía, y que
se corrigieron en los documentos:

- **PKCE** estaba declarado en el realm pero no se usaba: el frontend inicia sesión con
  *password grant*.
- **«El único camino a la API es el gateway»** era cierto para HTTP, pero RabbitMQ también publicaba
  su puerto con credenciales por defecto.

## 5. Hallazgos y correcciones

Cada hallazgo tiene su issue en GitHub con la etiqueta `seguridad` y fue cerrado por el pull request
que lo corrige. Las rutas de código son relativas a `microservicios/`.

### 5.1 H-01 · Lectura de cualquier pregunta con su respuesta correcta

| | |
|---|---|
| **Severidad** | Alta |
| **Categoría** | OWASP A01 Broken Access Control · CWE-639 |
| **Issue / PR** | #27 / #37 |

**Descripción.** `GET /api/v1/preguntas/{id}` solo exigía estar autenticado. El gateway no tenía
regla por rol para esa ruta y `question-service` devolvía la pregunta sin comprobar quién la pedía.
Un usuario con rol ESTUDIANTE obtenía `correctOptionId` y la justificación de cualquier pregunta.

**Evidencia.** Reproducido el 2026-12-02 contra el stack en ejecución con `estudiante1`: respuesta
200 con la pregunta 1 y `correctOptionId=A`.

**Corrección.** Con identidad presente, el detalle solo lo leen el autor de la pregunta, un
ADMINISTRADOR o un REVISOR; el resto recibe 403. Las llamadas internas entre servicios, que no
llevan identidad, se conservan.

- `shared-contracts/.../common/security/RequestIdentity.java`: nueva regla `canReadQuestionOf`.
- `question-service/.../application/QuestionAuthoringFacade.java`: `findById(id, identity)`.
- `question-service/.../controller/QuestionController.java`: lee la identidad propagada.
- La misma regla se aplicó a `GET /questions/operations/{id}` (autor o administrador), con
  validación del formato del identificador.

**Pruebas.** `QuestionControllerTest`: `estudianteLeePreguntaPorIdRecibe403`, `autorAjenoRecibe403`,
`duenoAdminYRevisorReciben200`, `llamadaInternaSinIdentidadRecibe200`, `operacionAjenaDevuelve403`.
`QuestionAuthoringFacadeTest.detalleRestringido`. `RequestIdentityTest.quienLeeElDetalleDeUnaPregunta`.

**Verificación en ejecución.** Estudiante → 403; administrador, revisor y autor → 200 (sección 7).

### 5.2 H-02 · Suplantación del autor al crear una pregunta

| | |
|---|---|
| **Severidad** | Media |
| **Categoría** | OWASP A01 · CWE-639 |
| **Issue / PR** | #28 / #37 |

**Descripción.** `POST /questions` tomaba `authorId` del cuerpo de la petición y nunca leía la
identidad propagada por el gateway. Un AUTOR podía crear preguntas a nombre de otro usuario.

**Corrección.** Con identidad presente, el autor es siempre el del token; el `authorId` del cuerpo
se ignora. Se eligió ignorar en lugar de rechazar para no romper el frontend, que ya enviaba su
propio identificador.

**Pruebas.** `QuestionControllerTest.crearConAuthorIdAjenoQuedaANombreDelAutenticado`,
`crearSinIdentidadConservaAuthorIdDelCuerpo`; `QuestionAuthoringFacadeTest.crearUsaLaIdentidad`.

### 5.3 H-03 · Lecturas sin control por dato, paginación sin tope e inyección en el registro

| | |
|---|---|
| **Severidad** | Media |
| **Categoría** | OWASP A01, A03, A04 · CWE-117, CWE-190, CWE-209, CWE-770 |
| **Issue / PR** | #29 / #37 |

**Tabla 5.** Componentes del hallazgo H-03. Elaboración propia.

| Problema | Corrección | Prueba |
|---|---|---|
| Las observaciones de revisión las leía cualquier autenticado | Solo el autor, un revisor asignado a esa pregunta o un administrador; 404 si la pregunta no existe | `ReviewServiceTest.observacionesRestringidas`; `RevisionControllerTest.observacionesDeUnaPreguntaAjenaDevuelven403` |
| Consultar el estado de una pregunta creaba un registro para cualquier id | La lectura informa el estado inicial sin guardarlo; ids no positivos responden 400 | `LifecycleControllerTest.testConsultarElEstadoNoLoRegistra`, `testIdentificadorInvalidoDevuelve400` |
| Paginación sin límite: `page=2147483647&size=100` desbordaba un entero y terminaba en error 500 (CodeQL `java/tainted-arithmetic`) | `page >= 0` y `1 <= size <= 100`, con aritmética en `long`; filtros de texto de máximo 200 caracteres; consultas por lote con tope | `QuestionControllerTest.sizeFueraDeRangoDevuelve400`; `QuestionAuthoringFacadeTest.paginacionAcotada`; `LifecycleControllerTest.testConsultaEnLoteTieneTope` |
| Datos del usuario escritos en el registro sin limpiar (CodeQL `java/log-injection`) | Clase `LogSanitizer` en `shared-contracts`: reemplaza saltos de línea y caracteres de control y recorta a 500 caracteres. Aplicada en los cuatro servicios que registran datos externos | `LogSanitizerTest` (4 pruebas) |
| Dos manejadores devolvían al cliente el mensaje interno de la excepción | Mensaje fijo y genérico; el detalle va al registro | `solicitudMalFormadaNoRevelaDetalles` en question y review |
| `@CrossOrigin(origins="*")` en los controladores de cinco servicios y un `CorsConfig` abierto | Retirados: solo el gateway gestiona CORS | Una prueba por servicio verifica que no se responde `Access-Control-Allow-Origin` |

### 5.4 H-04 · Dependencias de una línea sin soporte

| | |
|---|---|
| **Severidad** | Alta |
| **Categoría** | OWASP A06 Vulnerable and Outdated Components · CWE-1104 |
| **Issue / PR** | #30 / #38 |

Se detalla en la sección 6.

### 5.5 H-05 · Gateway: CORS abierto, token sin validar por cliente, sin límite de peticiones ni auditoría

| | |
|---|---|
| **Severidad** | Media |
| **Categoría** | OWASP A05, A07, A09 · CWE-942, CWE-307, CWE-778 |
| **Issue / PR** | #31 / #38 |

**Tabla 6.** Componentes del hallazgo H-05. Elaboración propia.

| Problema | Corrección | Configuración |
|---|---|---|
| CORS `*` con todos los métodos y cabeceras: un preflight desde `http://evil.example` era aceptado | Solo el origen del frontend; métodos `GET, POST, PUT, OPTIONS`; cabeceras `Authorization, Content-Type`; sin credenciales | `FRONTEND_ORIGINS` (por defecto `http://localhost:5173`), `FRONTEND_ALLOWED_METHODS`, `FRONTEND_ALLOWED_HEADERS` |
| No se validaba para qué cliente se emitió el token ni se fijaba el algoritmo | `AuthorizedClientValidator` exige `azp` o `aud` del cliente esperado; el decodificador solo acepta RS256, además de firma, emisor y vigencia | `KEYCLOAK_CLIENT_ID` (por defecto `banco-preguntas-frontend`) |
| Sin límite de peticiones en el inicio de sesión | `AuthRateLimitFilter`: ventana fija por IP en `/api/v1/auth/**`; responde 429 con `Retry-After` | `AUTH_RATE_LIMIT_MAX_REQUESTS` (20), `AUTH_RATE_LIMIT_WINDOW_SECONDS` (60), `AUTH_RATE_LIMIT_ENABLED` |
| Los 401 y 403 no se registraban | `SecurityAuditLogger`, logger `AUDITORIA_SEGURIDAD`: evento, estado, método, ruta, usuario e IP. Nunca escribe el token ni la cadena de consulta | — |
| Cabeceras de seguridad solo por los valores por defecto del framework | `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store` y `Content-Security-Policy` por ruta (estricta para la API, la necesaria para Swagger UI) | — |
| Actuator permitía crear, borrar y refrescar rutas | Endpoint `gateway` de solo lectura; la consulta sigue exigiendo ADMINISTRADOR | `management.endpoints.access.max-permitted: read-only` |

Ejemplo real de un evento de auditoría:

```text
WARN AUDITORIA_SEGURIDAD : evento=LIMITE_DE_PETICIONES estado=429 metodo=POST ruta="/api/v1/auth/token" usuario="anonimo" ip=172.23.0.1 credencial=ausente
```

**Pruebas (34 nuevas en el gateway, que pasa de 19 a 53).**

- `JwtValidationTest` (8): tokens firmados de verdad contra un JWKS local. Se rechazan con 401 el
  token de otro cliente, sin cliente, con otro algoritmo (RS512, PS256 y HS256 firmado con la llave
  pública), con firma ajena, de otro emisor y vencido.
- `GatewayCorsTest` (5), `SecurityAuditLoggerTest` (6), `SecurityHeadersTest` (3),
  `AuthRateLimitFilterTest` (7), `AuthRateLimitTest` (3) y dos pruebas de Actuator en
  `GatewaySecurityTest`.

Antes de este trabajo las pruebas del gateway usaban un JWT simulado y no comprobaban la firma;
`JwtValidationTest` cierra ese vacío.

La protección CSRF sigue desactivada **a propósito**: la API no usa cookies ni sesión, el JWT viaja
en la cabecera `Authorization` y CORS no admite credenciales. Quedó justificado en el código y la
alerta de CodeQL se descartó con ese motivo.

### 5.6 H-06 · Puertos publicados en todas las interfaces con credenciales por defecto

| | |
|---|---|
| **Severidad** | Media |
| **Categoría** | OWASP A05 Security Misconfiguration · CWE-668, CWE-1392 |
| **Issue / PR** | #32 / #36 |

**Descripción.** Docker Compose publicaba en `0.0.0.0` RabbitMQ (`guest/guest`), la consola de
Keycloak (`admin/admin`), el gateway y el frontend; el monolito, PostgreSQL (`postgres/postgres`).
Cualquier equipo de la misma red llegaba a consolas con credenciales conocidas y, por AMQP, podía
publicar comandos sin pasar por el gateway. El compose de depuración publicaba además los
microservicios, que no validan JWT.

**Corrección.**

- Todos los puertos se publican en `127.0.0.1`. La variable `BIND_ADDRESS` permite abrirlos de forma
  consciente, con la advertencia documentada en `.env.example`.
- El compose de depuración fija `127.0.0.1` sin variable.
- `FRONTEND_ORIGINS` deja de valer `*` por defecto.

**Verificación.** `docker compose config`: los 11 puertos resuelven a `127.0.0.1`. En ejecución,
`docker ps` muestra `127.0.0.1:8088->8080/tcp` y equivalentes.

### 5.7 H-07 · Frontend sin cabeceras de seguridad y con una caída remota

| | |
|---|---|
| **Severidad** | Media |
| **Categoría** | OWASP A05 · CWE-693, CWE-248, CWE-22 |
| **Issue / PR** | #33 / #36 |

**Tabla 7.** Componentes del hallazgo H-07. Elaboración propia.

| Problema | Corrección |
|---|---|
| `GET /%` lanzaba una excepción sin capturar y **terminaba el proceso** | Responde 400; el manejador completo está envuelto para que ninguna excepción tumbe el servidor |
| Sin cabeceras de seguridad | CSP sin `unsafe-inline` ni `unsafe-eval`, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`, COOP y CORP en todas las respuestas |
| La protección contra salto de directorio comparaba por prefijo sin separador | Comparación con separador; se rechazan bytes nulos; solo GET y HEAD (405 al resto) |
| Interpolaciones en HTML sin pasar por `esc()` | Todas escapadas; los estilos en línea se sustituyeron por atributos `data-` aplicados por código, para cumplir la CSP |

CSP resultante:

```text
default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self';
connect-src 'self' <origen del gateway>; form-action 'self'; base-uri 'none'; frame-ancestors 'none'
```

**Pruebas.** `frontend/pruebas/servidor.test.mjs`: 10 pruebas con `node --test`, ejecutadas en el
canal. Se comprobó además con un navegador sin interfaz que la aplicación carga sin violaciones de
la CSP.

### 5.8 H-08 · Endurecimiento de contenedores e imágenes base

| | |
|---|---|
| **Severidad** | Baja |
| **Categoría** | OWASP A05 · CIS Docker Benchmark |
| **Issue / PR** | #34 / #36 y #39 |

**Corrección.**

- Los siete servicios Java y el frontend corren con `no-new-privileges`, sin capacidades de Linux
  (`cap_drop: ALL`), con el sistema de archivos en solo lectura y con límite de memoria y de procesos.
- Healthcheck para el frontend y en los dos Dockerfile.
- Node 26 LTS en lugar de Node 20, que llegó a fin de vida.
- Las imágenes aplican los parches del sistema base al construirse (`apk upgrade`).
- La imagen del frontend elimina `npm`, `yarn` y `corepack`: el servidor no tiene dependencias y solo
  eran superficie de ataque (19 de las alertas altas de la imagen venían de ahí).
- La imagen de los microservicios ya no oculta los fallos de descarga de Maven.

**Verificación.** Las siete imágenes Java arrancaron con las restricciones y quedaron sanas. Trivy
sobre las dos imágenes reconstruidas: 0 vulnerabilidades altas o críticas con arreglo.

### 5.9 H-09 · Rama `main` sin protección

| | |
|---|---|
| **Severidad** | Baja |
| **Issue** | #35, **abierto** |

`main` admite push forzado y fusionar sin que pasen las verificaciones. La regla de rama debe
crearla el propietario del repositorio desde **Settings → Rules → Rulesets**: impedir el push
forzado y el borrado, y exigir los trabajos de los flujos `Pruebas` y `Seguridad`. Es el único
hallazgo que queda pendiente.

### 5.10 Alertas de CodeQL

**Tabla 8.** Estado final de las alertas de CodeQL. Elaboración propia.

| Regla | Ubicación | Resultado |
|---|---|---|
| `java/tainted-arithmetic` | `PageResult.java` | **Corregida** (H-03) |
| `java/log-injection` (2) | `QuestionAuthoringFacade.java`, `LifecycleClient.java` | **Corregidas** (H-03) |
| `java/spring-disabled-csrf-protection` (3 ubicaciones) | `SecurityConfig.java` | Descartadas: decisión deliberada y justificada (sección 5.5) |
| `java/user-controlled-bypass` | `QuestionSpecifications.java` | Falso positivo: el condicional decide un filtro de búsqueda; la autorización se aplica antes |
| `java/tainted-arithmetic` | `InMemoryReviewRepository.java` | Descartada: código de pruebas |
| `js/bad-code-sanitization` | `pruebas-e2e/cdp.mjs` | Descartada: guion de pruebas, no se despliega |
| `java/insecure-smtp-ssl`, `java/tainted-arithmetic`, `java/log-injection` | Monolito del corte 1 | Descartadas: código histórico fuera del alcance de soporte |

Cada descarte quedó registrado en GitHub con su motivo y su comentario.

### 5.11 Cambio posterior: resumen del banco para el administrador

Después de cerrar los hallazgos se agregó al frontend la pestaña **Resumen**: una gráfica circular
con las preguntas por estado, el total al centro y una tabla con cantidades y porcentajes. Retoma
la vista Observer de la interfaz Swing del primer corte; en la web no hay un sujeto en memoria al
que suscribirse, así que la vista consulta al API cada 10 segundos mientras está abierta. Se
revisó con los mismos criterios que el resto del trabajo, para confirmar que una función nueva no
reabre lo corregido.

![Resumen del banco para el administrador](arquitectura/diagramas/frontend-resumen-admin.png)

**Figura 1.** Pestaña Resumen con la sesión del administrador. Elaboración propia.

**Tabla 18.** Revisión de seguridad de la vista de resumen. Elaboración propia.

| Aspecto | Cómo queda |
|---|---|
| Quién la ve | Solo el rol `ADMINISTRADOR`: la pestaña no se construye para los demás roles |
| Dónde se aplica el control | En el servidor, no en la pestaña. La vista usa `GET /api/v1/preguntas?status=…&size=1`, que ya filtra por identidad: con las mismas consultas el administrador obtiene 35 preguntas, `autor1` solo las 20 suyas y `estudiante1` ninguna |
| Superficie nueva | Ninguna: no hay endpoints, permisos ni dependencias nuevas |
| Datos que viajan | Solo el total por estado que informa la paginación (`size=1`), no el contenido de las preguntas |
| CSP | El SVG se crea con el DOM (`createElementNS`) y los colores van en atributos, sin `style` en línea ni scripts en línea; la política de la sección 5.7 no cambió |
| Inyección en HTML | Los textos de la gráfica se escriben con `textContent` y los de la tabla pasan por `esc()` |
| Carga sobre el API | 6 consultas cada 10 segundos, solo con la pestaña abierta; el refresco se detiene al cambiar de pestaña y al cerrar sesión |

**Verificación.** En un navegador sin interfaz contra el stack real: el administrador ve la pestaña
con los datos de la base, el autor no la ve y no se registra ninguna violación de la CSP. El pull
request #43 pasó las 15 comprobaciones del canal y *Code scanning* siguió en 0 alertas abiertas.

## 6. Migración de dependencias

### 6.1 Decisión

**Tabla 9.** Versiones antes y después. Elaboración propia.

| Componente | Antes | Después |
|---|---|---|
| Spring Boot (microservicios y monolito) | 3.3.4 | 4.1.3 |
| Spring Cloud | 2023.0.3 | 2025.1.5 (Gateway 5.0.5) |
| Spring Framework | 6.1.13 | 7.0.11 |
| Spring Security | 6.3.3 | 7.1.3 |
| Tomcat embebido | 10.1.30 | 11.0.27 |
| Netty | 4.1.113 | 4.2.20 |
| Jackson | 2.17.2 | 3.1.8 |
| Bouncy Castle | 1.78 | 1.85.2 |
| Cliente AMQP | 5.21.0 | 5.37.1 |
| Driver PostgreSQL | 42.7.4 | 42.7.14 |
| springdoc | 2.6.0 | 3.2.0 |
| Flyway (monolito) | 10.15.0 fijado | 12.4.0, gestionado por el BOM |
| Node (imagen del frontend y canal) | 20, fin de vida | 26 LTS |

Por qué la línea 4.1 y no otra, según el calendario oficial de soporte consultado el 2026-12-02:

- **3.5.x** terminó su soporte gratuito el 2026-06-30: habría seguido sin soporte.
- **4.0.x** termina el 2026-12-31 y trae un cliente AMQP por debajo de la versión corregida.
- **4.1.x** tiene soporte hasta el 2027-07-31, igual que el tren 2025.1 de Spring Cloud, que la
  declara compatible.
- **4.2.0** se publicó el 2026-11-19: demasiado reciente para una entrega.

Además, varias de las vulnerabilidades críticas de Spring MVC y WebFlux solo tenían arreglo en
Spring Framework 7, es decir, fuera de toda la línea 3.x.

### 6.2 Cambios que exigió

- El starter del gateway pasa a `spring-cloud-starter-gateway-server-webflux` y sus propiedades a
  `spring.cloud.gateway.server.webflux.*`.
- Starters modularizados: `spring-boot-starter-webmvc`, `spring-boot-starter-flyway`,
  `spring-boot-starter-restclient` y los de pruebas correspondientes.
- En las pruebas, `@MockBean` pasa a `@MockitoBean` y cambian los paquetes de `@WebMvcTest`,
  `@DataJpaTest` y `TestRestTemplate`.
- En código productivo solo cambió un archivo de los microservicios (`ReviewServiceConfig.java`, por
  el nuevo paquete de `RestTemplateBuilder`) y dos del monolito.

Efecto visible: Spring Boot 4 serializa con Jackson 3, que ordena alfabéticamente las propiedades
JSON. Cambia el orden de las claves, no sus nombres ni sus valores.

### 6.3 Medición

**Tabla 10.** Vulnerabilidades en dependencias Maven según Trivy. Elaboración propia.

| | Críticas | Altas | Medias | Bajas |
|---|---|---|---|---|
| Antes (158 paquetes) | 15 | 67 | 81 | 20 |
| Después | 0 | 0 | 0 | 0 |

El escaneo posterior resolvió más paquetes que el anterior, así que el cero no proviene de un escaneo
vacío. No hizo falta fijar a mano ninguna dependencia transitiva.

## 7. Verificación sobre el sistema en ejecución

El 2026-12-03 se reconstruyó el stack completo con `docker compose up -d --build` a partir de `main`
y se probó con tokens reales emitidos por Keycloak. Los 15 contenedores quedaron sanos.

**Tabla 11.** Comprobaciones contra el stack real. Elaboración propia.

La columna «Antes» combina lo que se reprodujo el 2026-12-02 sobre el stack anterior (lectura de la
pregunta, preflight de CORS, cabeceras falsificadas, Actuator con estudiante y caída del frontend) con
lo que se deduce del código para las demás filas.

| Comprobación | Antes | Después |
|---|---|---|
| `GET /preguntas/7` con token de **estudiante** | 200, con la respuesta correcta | **403** |
| `GET /preguntas/7` con administrador, revisor y autor | 200 | 200 |
| `GET /revisiones/pregunta/7` con estudiante | 200 | **403** |
| `GET /preguntas?size=100000` | Aceptado | **400** |
| `GET /preguntas` sin token | 401 | 401 |
| Estudiante con cabeceras `X-User-Id: 1` y `X-User-Roles: ADMINISTRADOR` falsificadas | 403 | 403 |
| Preflight CORS desde `http://evil.example` | Aceptado | **403** |
| Preflight CORS desde `http://localhost:5173` | 200 | 200 |
| `POST /actuator/gateway/refresh` como administrador | 200 | **404** |
| `GET /actuator/gateway/routes` como estudiante | 403 | 403 |
| 24 intentos seguidos de inicio de sesión | Sin límite | 16 atendidos y **8 con 429** (el cupo de 20 ya llevaba 4 inicios de sesión) |
| Evento en el registro de auditoría | No existía | `evento=LIMITE_DE_PETICIONES estado=429 ...` |
| `GET /%` al frontend | El proceso terminaba | **400**, y la siguiente petición responde 200 |
| Cabecera `Content-Security-Policy` en gateway y frontend | Ausente | Presente |
| Puertos publicados | `0.0.0.0` | `127.0.0.1` |
| Inicio de sesión real de los cuatro roles con Spring Boot 4 | — | Correcto: el validador de cliente acepta los tokens de Keycloak |

La última fila importa: la validación del cliente del token y la migración solo se habían probado
con un JWKS local; aquí se confirmaron contra el Keycloak real.

## 8. Resultados: antes y después

**Tabla 12.** Alertas de *Code scanning* en GitHub al cierre del trabajo (rama `main`, commit `1074e7b`). Elaboración propia.

| Herramienta | Corregidas | Descartadas con justificación | Abiertas |
|---|---|---|---|
| Trivy · críticas | 6 | 0 | 0 |
| Trivy · altas | 110 | 0 | 0 |
| Trivy · medias y bajas | 176 | 0 | 0 |
| CodeQL | 4 | 8 | 0 |

**No queda ninguna alerta abierta.** GitHub cuenta una alerta por archivo y regla e incluye las
imágenes, por eso estas cifras no coinciden una a una con las de Trivy de la tabla 10. De las cuatro
alertas de CodeQL que GitHub marca como corregidas, tres lo son por cambios en el código; la cuarta
es la de CSRF, que cambió de línea al editar el archivo y se descartó en su nueva ubicación.

**Tabla 13.** Pruebas automáticas. Elaboración propia.

| Proyecto | Antes | Después |
|---|---|---|
| Microservicios | 160 | 230 |
| · de ellas, en el gateway | 19 | 53 |
| Frontend | 0 | 10 |
| Monolito | 123 | 123 |
| Dominio DDD | 22 | 22 |

De las 80 pruebas nuevas, todas verifican un control de seguridad. Para las de autorización se
comprobó que fallan al deshacer el arreglo.

**Tabla 14.** Cobertura de OWASP Top 10 (2021). Elaboración propia.

| Categoría | Antes | Después |
|---|---|---|
| A01 Control de acceso | Buena, con tres huecos explotables | Huecos cerrados y cubiertos por pruebas |
| A02 Fallos criptográficos | JWT RS256; sin TLS | Algoritmo fijado; TLS sigue fuera del alcance local |
| A03 Inyección | JPA y escape en el frontend | Además CodeQL, registro saneado y CSP |
| A04 Diseño inseguro | Gateway único y fallo cerrado | Además límites de paginación y de peticiones |
| A05 Configuración insegura | CORS abierto, puertos en `0.0.0.0`, sin cabeceras | Corregido; quedan las credenciales de demostración |
| A06 Componentes vulnerables | Sin medir; 15 críticas | 0 críticas y altas; detección continua |
| A07 Autenticación | Keycloak y bloqueo por fuerza bruta | Además validación de cliente y límite de intentos |
| A08 Integridad | Sin controles en el canal | Acciones por SHA, mínimo privilegio, Gitleaks |
| A09 Registro y monitoreo | Débil | Auditoría de 401, 403 y 429 |
| A10 SSRF | Por diseño | Sin cambio |

## 9. Trazabilidad en GitHub

**Tabla 15.** Hallazgo, issue y pull request. Elaboración propia.

| Hallazgo | Severidad | Issue | Pull request | Estado |
|---|---|---|---|---|
| H-01 Lectura de preguntas con respuesta | Alta | #27 | #37 | Corregido |
| H-02 Suplantación de autor | Media | #28 | #37 | Corregido |
| H-03 Lecturas, paginación y registro | Media | #29 | #37 | Corregido |
| H-04 Dependencias sin soporte | Alta | #30 | #38 | Corregido |
| H-05 Endurecimiento del gateway | Media | #31 | #38 | Corregido |
| H-06 Puertos y credenciales por defecto | Media | #32 | #36 | Corregido |
| H-07 Frontend | Media | #33 | #36 | Corregido |
| H-08 Contenedores e imágenes | Baja | #34 | #36, #39 | Corregido |
| H-09 Protección de `main` | Baja | #35 | — | **Pendiente** |

**Tabla 16.** Pull requests del trabajo. Elaboración propia.

| PR | Contenido | Commit de fusión |
|---|---|---|
| #25 | Canal DevSecOps, política de seguridad y registro | `9f3bbff` |
| #26 | Resultados de la primera ejecución del canal | `bbe6b87` |
| #36 | Puertos, contenedores y frontend | `20a9e0f` |
| #37 | Autorización por dato, límites y registro | `547efb1` |
| #38 | Spring Boot 4.1 y endurecimiento del gateway | `6321703` |
| #39 | Parches de las imágenes base e informe técnico | `1074e7b` |
| #40 | Reintentos de descarga de Maven en el canal | `508e51d` |
| #41, #42 | Banco de preguntas de demostración y retiro de entregables del repositorio | `c11c30e`, `da584e7` |
| #43 | Resumen del banco para el administrador y reintentos en la construcción de la imagen | `705e23a` |

Dónde verlo en GitHub:

- **Issues**, filtro `label:seguridad`: los hallazgos y su cierre.
- **Security → Code scanning**, filtro `is:closed`: las alertas corregidas, con el commit que las cerró.
- **Security → Policy** y **Advisories**: la política y el canal de reporte privado.
- **Actions → Seguridad**: las ejecuciones del canal.

## 10. Riesgo residual aceptado

Lo que no se corrigió y por qué. El entorno es académico y se ejecuta en un solo equipo.

**Tabla 17.** Riesgo residual. Elaboración propia.

| Riesgo | Por qué se acepta | Qué se haría en producción |
|---|---|---|
| Credenciales de demostración (`admin/admin123`, `guest/guest`, `admin/admin` de Keycloak) | Son necesarias para la sustentación; los puertos ya solo se publican en el propio equipo | Contraseñas por variable sin valor por defecto y gestor de secretos |
| Sin TLS en ningún tramo | Todo el tráfico es local | TLS en el gateway y Keycloak en modo `start` |
| *Password grant* con cliente público | Suficiente para el alcance del curso | Authorization Code + PKCE |
| Los microservicios confían en las cabeceras `X-User-*` | Solo el gateway los alcanza en la red de Docker; el modo depuración queda en `127.0.0.1` | mTLS o validación del JWT en cada servicio |
| El REVISOR lee el detalle de cualquier pregunta, no solo de las asignadas | Limitarlo exige que `question-service` consulte a `review-service` | Regla por asignación |
| El estado del ciclo de vida lo lee cualquier autenticado | Solo expone el estado, no el contenido | Regla por rol en el gateway |
| El límite de peticiones es por instancia y en memoria; detrás de Docker varios clientes pueden compartir IP | Hay una sola instancia del gateway | Limitador distribuido |
| El listado pagina en memoria | El volumen de datos es pequeño | Paginación en base de datos |
| Contenedores de terceros sin endurecer | Necesitan capacidades y escritura al arrancar | Imágenes endurecidas del proveedor |
| Swagger UI público | Facilita la sustentación | Restringirlo por rol |
| Monolito del corte 1 con contraseñas en texto plano | Código histórico, no se ejecuta en el corte 3 | Retirarlo |

No se evaluó la explotabilidad real de cada una de las vulnerabilidades de dependencias: se optó por
eliminarlas todas mediante la migración.

## 11. Cómo reproducir las comprobaciones

Secretos en todo el historial:

```bash
docker run --rm -v "$PWD":/repo zricethezav/gitleaks:latest git /repo --log-opts="--all" -c /repo/.gitleaks.toml
```

Dependencias, Dockerfile y Compose:

```bash
docker run --rm -v "$PWD":/repo aquasec/trivy fs --scanners vuln,misconfig /repo
```

Pruebas automáticas:

```bash
(cd microservicios && mvn -B test)     # 230 pruebas
node --test frontend/pruebas/          # 10 pruebas
```

Lectura de una pregunta con rol de estudiante (debe responder 403), con el stack levantado:

```bash
G=http://localhost:8080/api/v1
T=$(curl -s -X POST $G/auth/token -d "grant_type=password&client_id=banco-preguntas-frontend&username=estudiante1&password=estudiante123" \
    | python3 -c "import sys,json;print(json.load(sys.stdin)['access_token'])")
curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer $T" $G/preguntas/7
```

Registro de auditoría del gateway:

```bash
docker logs bp-api-gateway 2>&1 | grep AUDITORIA_SEGURIDAD
```

## 12. Conclusiones

- **Medir cambió el diagnóstico.** Antes de instrumentar el canal, la seguridad del proyecto se
  describía por lo que se había construido. Al medir aparecieron 15 vulnerabilidades críticas y un
  hueco de autorización que ninguna prueba cubría.
- **La autorización por rol no basta.** El gateway protegía bien por rol, pero la fuga estaba en una
  regla por dato que faltaba. Las pruebas nuevas cubren justamente ese nivel.
- **Cada corrección quedó atada a una prueba y a una verificación.** Ochenta pruebas nuevas y una
  comprobación sobre el sistema real con tokens de Keycloak.
- **La seguridad queda continua.** Un cambio que introduzca un secreto o una dependencia con
  vulnerabilidad alta no pasa el pull request, y cada lunes el canal vuelve a medir aunque nadie
  toque el código.
- **Queda un pendiente y un riesgo declarado.** Proteger la rama `main` (issue #35) y los riesgos
  propios del entorno local, que la sección 10 enumera con lo que haría falta para producción.
