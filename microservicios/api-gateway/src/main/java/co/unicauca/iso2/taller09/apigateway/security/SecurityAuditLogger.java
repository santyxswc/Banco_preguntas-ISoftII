package co.unicauca.iso2.taller09.apigateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;

/**
 * Registro de auditoría de seguridad del gateway: deja constancia de cada petición rechazada
 * (401 sin autenticar, 403 sin permiso, 429 por exceso de intentos) en el logger dedicado
 * {@value #LOGGER_NAME}, a nivel WARN, para poder separarlo y conservarlo aparte del log técnico.
 * <p>
 * Es una clase de utilidad sin estado (un único punto de escritura de eventos, al estilo de una
 * <b>fachada</b> sobre SLF4J). Cada evento lleva método, ruta, usuario (si lo hay) e IP de origen.
 * Nunca se escribe el token ni la cadena de consulta, y todo valor que viene del cliente se
 * neutraliza antes de registrarlo: los saltos de línea y demás caracteres de control se sustituyen
 * para que nadie pueda falsificar líneas del log (inyección de log, CWE-117).
 */
public final class SecurityAuditLogger {

    /** Nombre del logger de auditoría; sirve para dirigirlo a un archivo o colector propio. */
    public static final String LOGGER_NAME = "AUDITORIA_SEGURIDAD";

    static final String ANONIMO = "anonimo";
    static final String DESCONOCIDA = "desconocida";
    private static final int MAX_LENGTH = 200;

    private static final Logger AUDITORIA = LoggerFactory.getLogger(LOGGER_NAME);

    private SecurityAuditLogger() {
    }

    /**
     * Registra una petición rechazada.
     *
     * @param evento  tipo de evento, p. ej. {@code AUTENTICACION_FALLIDA} o {@code ACCESO_DENEGADO}
     * @param status  código HTTP con el que se responde
     * @param usuario nombre del usuario autenticado, o {@code null} si la petición es anónima
     */
    public static void rejected(ServerWebExchange exchange, String evento, HttpStatusCode status, String usuario) {
        ServerHttpRequest request = exchange.getRequest();
        AUDITORIA.warn("evento={} estado={} metodo={} ruta=\"{}\" usuario=\"{}\" ip={} credencial={}",
                evento, status.value(), sanitize(request.getMethod().name()),
                sanitize(request.getPath().value()),
                usuario == null || usuario.isBlank() ? ANONIMO : sanitize(usuario),
                clientIp(exchange), credential(request));
    }

    /** IP del cliente tal como la ve el gateway (no se confía en cabeceras que el cliente puede falsificar). */
    public static String clientIp(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null) {
            return DESCONOCIDA;
        }
        return sanitize(remote.getAddress() != null ? remote.getAddress().getHostAddress() : remote.getHostString());
    }

    /** Solo se anota si la petición traía credencial y de qué tipo; el valor del token jamás se escribe. */
    private static String credential(ServerHttpRequest request) {
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || authorization.isBlank()) {
            return "ausente";
        }
        return authorization.regionMatches(true, 0, "Bearer ", 0, 7) ? "bearer" : "otro-esquema";
    }

    /**
     * Neutraliza un valor controlado por el cliente: sustituye por {@code _} los caracteres de
     * control (CR, LF, tabuladores, escapes ANSI), los separadores de línea Unicode y las comillas
     * dobles (ruta y usuario se escriben entre comillas para que no puedan simular otros campos), y lo recorta.
     */
    static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder(Math.min(value.length(), MAX_LENGTH));
        for (int i = 0; i < value.length() && clean.length() < MAX_LENGTH; i++) {
            char c = value.charAt(i);
            boolean peligroso = Character.isISOControl(c) || c == '"' || c == '\u2028' || c == '\u2029' || c == '\u0085';
            clean.append(peligroso ? '_' : c);
        }
        return clean.toString();
    }
}
