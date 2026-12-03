# Política de seguridad

Banco de Preguntas Saber Pro — Ingeniería de Software II, Universidad del Cauca (2026.2).

Este es un proyecto académico que se ejecuta en un equipo local con Docker Compose. No hay un
despliegue público ni datos reales de personas: los usuarios y contraseñas que aparecen en el
repositorio son de demostración.

## Versiones con soporte

| Versión | Soporte de seguridad |
|---|---|
| Rama `main` (corte 3: microservicios + Keycloak + Docker Compose) | Sí |
| `banco-preguntas/` (monolito del corte 1) | No: se conserva como referencia histórica |
| Ramas y etiquetas anteriores | No |

## Cómo reportar una vulnerabilidad

**No abra un issue público.** Use el reporte privado de GitHub:

1. Entre a la pestaña **Security** del repositorio.
2. Elija **Report a vulnerability**
   ([enlace directo](https://github.com/santyxswc/Banco_preguntas-ISoftII/security/advisories/new)).
3. Describa el problema, los pasos para reproducirlo, el impacto y, si la tiene, una propuesta de
   corrección.

El reporte solo lo ven los responsables del repositorio hasta que se publique la corrección.

| Etapa | Plazo objetivo |
|---|---|
| Acuse de recibo | 3 días hábiles |
| Evaluación y severidad | 7 días hábiles |
| Corrección o plan de mitigación | Según severidad; alta o crítica, antes de la siguiente entrega |

## Alcance

Dentro del alcance:

- El API Gateway y los microservicios de `microservicios/`.
- El frontend de `frontend/`.
- La configuración del realm de Keycloak, los Dockerfile y el `docker-compose.yml`.
- Los flujos de GitHub Actions de `.github/`.

Fuera del alcance:

- Las credenciales de demostración documentadas (`admin/admin123`, `guest/guest`, etc.): son
  intencionales para la sustentación y están registradas como riesgo aceptado.
- La ausencia de TLS y el modo `start-dev` de Keycloak en el entorno local.
- El monolito del corte 1.
- Vulnerabilidades de terceros (Keycloak, RabbitMQ, PostgreSQL): repórtelas a su proyecto.

## Qué controles hay

| Capa | Control |
|---|---|
| Identidad | Keycloak como proveedor externo; ningún microservicio guarda contraseñas |
| Autenticación | JWT RS256 validado en el API Gateway (firma por JWKS, emisor, vigencia y cliente); límite de intentos de inicio de sesión |
| Autorización | Reglas por rol en el gateway y por dato en los servicios; cabeceras de identidad falsificadas se descartan |
| Red | Solo el gateway, el frontend, Keycloak y RabbitMQ publican puertos, y únicamente en `127.0.0.1`; CORS restringido al origen del frontend |
| Auditoría | Los 401, 403 y 429 se registran en el gateway, sin el token |
| Frontend | Content-Security-Policy sin `unsafe-inline` y cabeceras de seguridad |
| Contenedores | Imágenes multi-etapa, usuario sin privilegios, sin capacidades, sistema de archivos de solo lectura y límites de memoria y procesos |
| Canal de entrega | CodeQL, Gitleaks, revisión de dependencias y Trivy en cada pull request; Dependabot semanal |
| Repositorio | Secret scanning con protección de push, alertas de Dependabot y reporte privado de vulnerabilidades |

Los hallazgos, sus correcciones y su verificación están en
[`INFORME_TECNICO_SEGURIDAD.md`](INFORME_TECNICO_SEGURIDAD.md); la línea base y la evidencia en el código, en
[`arquitectura/10-registro-seguridad-devsecops.md`](arquitectura/10-registro-seguridad-devsecops.md).
