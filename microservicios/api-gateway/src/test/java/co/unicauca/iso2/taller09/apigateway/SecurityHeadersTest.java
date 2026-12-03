package co.unicauca.iso2.taller09.apigateway;

import co.unicauca.iso2.taller09.apigateway.security.ContentSecurityPolicyWriter;
import co.unicauca.iso2.taller09.apigateway.security.UserIdentityResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cabeceras de seguridad que el gateway añade a todas las respuestas, incluidas las de error:
 * {@code nosniff}, {@code X-Frame-Options: DENY}, {@code Referrer-Policy: no-referrer},
 * {@code Cache-Control} sin almacenamiento y una {@code Content-Security-Policy} estricta para
 * la API y otra, la mínima necesaria, para Swagger UI.
 */
@SpringBootTest(properties = {
        "QUESTION_SERVICE_ROUTE=http://127.0.0.1:1",
        "USER_SERVICE_URL=http://127.0.0.1:1",
        "KEYCLOAK_URL=http://127.0.0.1:1"
})
@AutoConfigureWebTestClient
class SecurityHeadersTest {

    @Autowired
    private WebTestClient client;

    @MockitoBean
    private UserIdentityResolver resolver;

    private static WebTestClient.ResponseSpec conCabecerasComunes(WebTestClient.ResponseSpec respuesta) {
        return respuesta
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectHeader().valueEquals("Referrer-Policy", "no-referrer");
    }

    @Test
    @DisplayName("Las respuestas de la API llevan las cabeceras de seguridad y una CSP estricta")
    void laApiRespondeConCabecerasDeSeguridad() {
        conCabecerasComunes(client.get().uri("/api/v1/preguntas").exchange().expectStatus().isUnauthorized())
                .expectHeader().valueEquals("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate")
                .expectHeader().valueEquals("Content-Security-Policy", ContentSecurityPolicyWriter.API_POLICY)
                .expectHeader().value("Content-Security-Policy", csp -> {
                    assertTrue(csp.contains("default-src 'none'"), csp);
                    assertTrue(csp.contains("frame-ancestors 'none'"), csp);
                });
    }

    @Test
    @DisplayName("Las rutas públicas (salud y especificación OpenAPI) también llevan las cabeceras")
    void lasRutasPublicasRespondenConCabecerasDeSeguridad() {
        conCabecerasComunes(client.get().uri("/v3/api-docs/swagger-config").exchange().expectStatus().isOk())
                .expectHeader().valueEquals("Content-Security-Policy", ContentSecurityPolicyWriter.API_POLICY);
        conCabecerasComunes(client.get().uri("/actuator/health").exchange())
                .expectHeader().valueEquals("Content-Security-Policy", ContentSecurityPolicyWriter.API_POLICY);
    }

    @Test
    @DisplayName("Swagger UI sigue cargando: su CSP permite los recursos del propio gateway")
    void swaggerUiRecibeUnaCspQueNoLoRompe() {
        conCabecerasComunes(client.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk())
                .expectHeader().valueEquals("Content-Security-Policy", ContentSecurityPolicyWriter.SWAGGER_POLICY)
                .expectBody(String.class).value(html ->
                        assertTrue(html.contains("swagger-ui"), html));
        conCabecerasComunes(client.get().uri("/swagger-ui/swagger-initializer.js").exchange().expectStatus().isOk())
                .expectHeader().valueEquals("Content-Security-Policy", ContentSecurityPolicyWriter.SWAGGER_POLICY);
    }
}
