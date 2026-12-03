package co.unicauca.iso2.taller09.apigateway.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Límite de peticiones al inicio de sesión: frena los ataques de fuerza bruta y de relleno de
 * credenciales contra las rutas públicas {@code /api/v1/auth/**} (obtener y cerrar el token).
 * <p>
 * Algoritmo de <b>ventana fija</b> en memoria: cada IP dispone de {@code max-requests} peticiones
 * por ventana de {@code window-seconds}; al superarlas el gateway responde {@code 429 Too Many
 * Requests} con la cabecera {@code Retry-After} (segundos que faltan para la siguiente ventana) y
 * deja el evento en el registro de auditoría. No necesita Redis ni otra infraestructura; a cambio,
 * el contador es propio de cada instancia del gateway y se reinicia con ella.
 * <p>
 * Patrón GoF <b>Chain of Responsibility</b>: es un eslabón ({@link WebFilter}) de la cadena de
 * filtros de WebFlux, colocado justo después de la cadena de seguridad para que la respuesta 429
 * también lleve las cabeceras CORS y de seguridad. Las peticiones {@code OPTIONS} (preflight) no
 * cuentan.
 * <p>
 * Propiedades: {@code gateway.rate-limit.auth.enabled}, {@code .max-requests} y {@code .window-seconds}.
 */
@Component
public class AuthRateLimitFilter implements WebFilter, Ordered {

    static final String AUTH_PREFIX = "/api/v1/auth/";
    /** La cadena de Spring Security se ejecuta con orden -100; este filtro va inmediatamente después. */
    static final int ORDER = -90;
    private static final int MAX_TRACKED_CLIENTS = 10_000;

    private final boolean enabled;
    private final int maxRequests;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /** Ventana de conteo de un cliente: instante en que empezó y peticiones recibidas desde entonces. */
    private record Window(long startedAt, int requests) {
    }

    @Autowired
    public AuthRateLimitFilter(@Value("${gateway.rate-limit.auth.enabled:true}") boolean enabled,
                               @Value("${gateway.rate-limit.auth.max-requests:20}") int maxRequests,
                               @Value("${gateway.rate-limit.auth.window-seconds:60}") long windowSeconds) {
        this(enabled, maxRequests, Duration.ofSeconds(windowSeconds), Clock.systemUTC());
    }

    AuthRateLimitFilter(boolean enabled, int maxRequests, Duration window, Clock clock) {
        if (maxRequests < 1 || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("gateway.rate-limit.auth: max-requests y window-seconds deben ser positivos");
        }
        this.enabled = enabled;
        this.maxRequests = maxRequests;
        this.windowMillis = window.toMillis();
        this.clock = clock;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!enabled || !limited(exchange)) {
            return chain.filter(exchange);
        }
        long now = clock.millis();
        Window window = windows.compute(SecurityAuditLogger.clientIp(exchange), (ip, current) ->
                current == null || now - current.startedAt() >= windowMillis
                        ? new Window(now, 1)
                        : new Window(current.startedAt(), current.requests() + 1));
        if (windows.size() > MAX_TRACKED_CLIENTS) {
            forgetExpired(now);
        }
        if (window.requests() <= maxRequests) {
            return chain.filter(exchange);
        }
        long retryAfterSeconds = Math.max(1, (window.startedAt() + windowMillis - now + 999) / 1000);
        return tooManyRequests(exchange, retryAfterSeconds);
    }

    private static boolean limited(ServerWebExchange exchange) {
        return exchange.getRequest().getMethod() != HttpMethod.OPTIONS
                && exchange.getRequest().getPath().value().startsWith(AUTH_PREFIX);
    }

    /** Evita que el mapa crezca sin límite si llegan peticiones desde muchísimas IP distintas. */
    private void forgetExpired(long now) {
        windows.values().removeIf(window -> now - window.startedAt() >= windowMillis);
        if (windows.size() > MAX_TRACKED_CLIENTS) {
            windows.clear();
        }
    }

    private static Mono<Void> tooManyRequests(ServerWebExchange exchange, long retryAfterSeconds) {
        SecurityAuditLogger.rejected(exchange, "LIMITE_DE_PETICIONES", HttpStatus.TOO_MANY_REQUESTS, null);
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"error\":\"TOO_MANY_REQUESTS\",\"message\":\"Demasiados intentos de inicio de sesión; "
                + "espere " + retryAfterSeconds + " segundos e intente de nuevo.\"}").getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
