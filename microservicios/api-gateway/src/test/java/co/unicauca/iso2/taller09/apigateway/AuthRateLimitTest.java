package co.unicauca.iso2.taller09.apigateway;

import co.unicauca.iso2.taller09.apigateway.security.UserIdentityResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Límite de peticiones del inicio de sesión con el gateway completo: con un máximo de 3 por
 * ventana, la cuarta petición a {@code /api/v1/auth/token} recibe 429 con {@code Retry-After}.
 * Keycloak no está levantado (puerto 1): las peticiones admitidas terminan en un error de
 * conexión, lo que importa es que no sean 429. El contexto se descarta tras cada prueba para
 * empezar con los contadores en cero.
 */
@SpringBootTest(properties = {
        "QUESTION_SERVICE_ROUTE=http://127.0.0.1:1",
        "USER_SERVICE_URL=http://127.0.0.1:1",
        "KEYCLOAK_URL=http://127.0.0.1:1",
        "AUTH_RATE_LIMIT_MAX_REQUESTS=3",
        "AUTH_RATE_LIMIT_WINDOW_SECONDS=120"
})
@AutoConfigureWebTestClient
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AuthRateLimitTest {

    private static final String FRONTEND = "http://localhost:5173";
    private static final String TOKEN = "http://localhost:8080/api/v1/auth/token";

    @Autowired
    private WebTestClient client;

    @MockitoBean
    private UserIdentityResolver resolver;

    private WebTestClient.ResponseSpec iniciarSesion() {
        return client.post().uri(TOKEN).header(HttpHeaders.ORIGIN, FRONTEND)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .bodyValue("grant_type=password&username=autor1&password=incorrecta").exchange();
    }

    @Test
    @DisplayName("Al superar el máximo de intentos de inicio de sesión responde 429 con Retry-After")
    void superarElLimiteRespondeDemasiadasPeticiones() {
        for (int intento = 1; intento <= 3; intento++) {
            iniciarSesion().expectStatus().value(status -> assertNotEquals(429, status));
        }

        iniciarSesion()
                .expectStatus().isEqualTo(429)
                .expectHeader().value(HttpHeaders.RETRY_AFTER, segundos -> {
                    int espera = Integer.parseInt(segundos);
                    assertTrue(espera >= 1 && espera <= 120, "Retry-After fuera de la ventana: " + espera);
                })
                // La respuesta 429 también lleva CORS y cabeceras de seguridad: el frontend puede leerla
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectBody().jsonPath("$.error").isEqualTo("TOO_MANY_REQUESTS");
    }

    @Test
    @DisplayName("El cierre de sesión comparte el límite con la obtención del token")
    void elLimiteCubreTodasLasRutasDeAutenticacion() {
        for (int intento = 1; intento <= 3; intento++) {
            iniciarSesion().expectStatus().value(status -> assertNotEquals(429, status));
        }

        client.post().uri("/api/v1/auth/logout").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .bodyValue("refresh_token=x").exchange().expectStatus().isEqualTo(429);
    }

    @Test
    @DisplayName("El límite no afecta al resto de la API ni cuenta los preflight")
    void elLimiteNoAfectaAOtrasRutas() {
        for (int intento = 1; intento <= 6; intento++) {
            client.get().uri("/api/v1/preguntas").exchange().expectStatus().isUnauthorized();
            client.get().uri("/v3/api-docs/swagger-config").exchange().expectStatus().isOk();
            client.options().uri(TOKEN).header(HttpHeaders.ORIGIN, FRONTEND)
                    .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST").exchange().expectStatus().isOk();
        }

        iniciarSesion().expectStatus().value(status -> assertNotEquals(429, status));
    }
}
