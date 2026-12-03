package co.unicauca.iso2.taller09.apigateway.security;

import org.springframework.http.HttpHeaders;
import org.springframework.security.web.server.header.ServerHttpHeadersWriter;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Escribe la cabecera {@code Content-Security-Policy} según la ruta pedida.
 * <ul>
 *   <li>La API y el resto del gateway solo devuelven JSON: política estricta
 *       ({@code default-src 'none'}), de modo que si un navegador llegara a interpretar una
 *       respuesta como HTML no cargaría ni ejecutaría nada.</li>
 *   <li>Swagger UI ({@code /swagger-ui/**} y {@code /webjars/**}) sí es una página: se le permite
 *       cargar sus propios scripts, estilos e imágenes del mismo origen, y nada externo.</li>
 * </ul>
 * En ambos casos {@code frame-ancestors 'none'} impide incrustar el gateway en otra página.
 * <p>
 * Patrón GoF <b>Strategy</b>: es una estrategia más de {@link ServerHttpHeadersWriter}, que Spring
 * Security ejecuta junto con las demás cabeceras de seguridad antes de confirmar la respuesta.
 */
public class ContentSecurityPolicyWriter implements ServerHttpHeadersWriter {

    public static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";

    /** Respuestas JSON: no se permite cargar ningún recurso. */
    public static final String API_POLICY =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /** Swagger UI: recursos solo del propio gateway; los estilos en línea los necesita la interfaz. */
    public static final String SWAGGER_POLICY = "default-src 'self'; script-src 'self'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; "
            + "connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

    @Override
    public Mono<Void> writeHttpHeaders(ServerWebExchange exchange) {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        if (!headers.containsHeader(CONTENT_SECURITY_POLICY)) {
            headers.set(CONTENT_SECURITY_POLICY, policyFor(exchange.getRequest().getPath().value()));
        }
        return Mono.empty();
    }

    static String policyFor(String path) {
        boolean swagger = path.equals("/swagger-ui.html") || path.startsWith("/swagger-ui/")
                || path.startsWith("/webjars/");
        return swagger ? SWAGGER_POLICY : API_POLICY;
    }
}
