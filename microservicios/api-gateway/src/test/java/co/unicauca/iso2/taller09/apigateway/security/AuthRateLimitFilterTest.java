package co.unicauca.iso2.taller09.apigateway.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas unitarias de la ventana fija de {@link AuthRateLimitFilter}, con un reloj controlado
 * para avanzar el tiempo sin esperar: conteo por IP, reinicio de la ventana y {@code Retry-After}.
 */
class AuthRateLimitFilterTest {

    /** Reloj de pruebas cuyo instante se adelanta a mano. */
    private static final class RelojManual extends Clock {
        private Instant ahora = Instant.parse("2026-12-02T10:00:00Z");

        void avanzar(Duration tiempo) {
            ahora = ahora.plus(tiempo);
        }

        @Override
        public Instant instant() {
            return ahora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final RelojManual reloj = new RelojManual();
    private final AtomicInteger enrutadas = new AtomicInteger();
    private final WebFilterChain cadena = exchange -> {
        enrutadas.incrementAndGet();
        return Mono.empty();
    };

    private AuthRateLimitFilter filtro(boolean activo, int maximo) {
        return new AuthRateLimitFilter(activo, maximo, Duration.ofSeconds(60), reloj);
    }

    private MockServerWebExchange pedir(AuthRateLimitFilter filtro, String ip, String ruta) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post(ruta)
                .remoteAddress(new InetSocketAddress(ip, 50000)));
        filtro.filter(exchange, cadena).block();
        return exchange;
    }

    private MockServerWebExchange iniciarSesion(AuthRateLimitFilter filtro, String ip) {
        return pedir(filtro, ip, "/api/v1/auth/token");
    }

    private static HttpStatusCode estado(MockServerWebExchange exchange) {
        return exchange.getResponse().getStatusCode();
    }

    @Test
    @DisplayName("Dentro del máximo las peticiones pasan; la siguiente recibe 429 y no se enruta")
    void bloqueaAlSuperarElMaximoDeLaVentana() {
        AuthRateLimitFilter filtro = filtro(true, 2);

        assertNull(estado(iniciarSesion(filtro, "198.51.100.1")));
        assertNull(estado(iniciarSesion(filtro, "198.51.100.1")));
        MockServerWebExchange bloqueada = iniciarSesion(filtro, "198.51.100.1");

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, estado(bloqueada));
        assertEquals("60", bloqueada.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(2, enrutadas.get());
    }

    @Test
    @DisplayName("Retry-After indica los segundos que faltan para que termine la ventana")
    void retryAfterDescuentaElTiempoTranscurrido() {
        AuthRateLimitFilter filtro = filtro(true, 1);
        iniciarSesion(filtro, "198.51.100.1");
        reloj.avanzar(Duration.ofSeconds(45));

        MockServerWebExchange bloqueada = iniciarSesion(filtro, "198.51.100.1");

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, estado(bloqueada));
        assertEquals("15", bloqueada.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("Al terminar la ventana el cliente vuelve a tener cupo")
    void laVentanaSeReinicia() {
        AuthRateLimitFilter filtro = filtro(true, 1);
        iniciarSesion(filtro, "198.51.100.1");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, estado(iniciarSesion(filtro, "198.51.100.1")));

        reloj.avanzar(Duration.ofSeconds(60));

        assertNull(estado(iniciarSesion(filtro, "198.51.100.1")));
        assertEquals(2, enrutadas.get());
    }

    @Test
    @DisplayName("El cupo es por IP: agotar el de un cliente no bloquea a otro")
    void cadaIpTieneSuPropioCupo() {
        AuthRateLimitFilter filtro = filtro(true, 1);
        iniciarSesion(filtro, "198.51.100.1");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, estado(iniciarSesion(filtro, "198.51.100.1")));

        assertNull(estado(iniciarSesion(filtro, "198.51.100.2")));
    }

    @Test
    @DisplayName("Solo se limitan las rutas de autenticación")
    void noLimitaOtrasRutas() {
        AuthRateLimitFilter filtro = filtro(true, 1);

        for (int i = 0; i < 5; i++) {
            assertNull(estado(pedir(filtro, "198.51.100.1", "/api/v1/preguntas")));
        }
        assertEquals(5, enrutadas.get());
    }

    @Test
    @DisplayName("Desactivado por configuración no limita nada")
    void desactivadoNoLimita() {
        AuthRateLimitFilter filtro = filtro(false, 1);

        for (int i = 0; i < 5; i++) {
            assertNull(estado(iniciarSesion(filtro, "198.51.100.1")));
        }
    }

    @Test
    @DisplayName("Una configuración sin sentido (máximo cero) se rechaza al arrancar")
    void rechazaConfiguracionInvalida() {
        assertThrows(IllegalArgumentException.class, () -> filtro(true, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new AuthRateLimitFilter(true, 5, Duration.ZERO, reloj));
    }
}
