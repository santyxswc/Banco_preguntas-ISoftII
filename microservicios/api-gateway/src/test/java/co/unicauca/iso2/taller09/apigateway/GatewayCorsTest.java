package co.unicauca.iso2.taller09.apigateway;

import co.unicauca.iso2.taller09.apigateway.security.UserIdentityResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Política CORS del gateway: solo el origen del frontend ({@code http://localhost:5173} por
 * defecto) con los métodos y cabeceras que este usa. Se comprueba con peticiones
 * <i>preflight</i> ({@code OPTIONS}), que es como el navegador pregunta antes de llamar a la API.
 */
@SpringBootTest(properties = {
        "QUESTION_SERVICE_ROUTE=http://127.0.0.1:1",
        "USER_SERVICE_URL=http://127.0.0.1:1",
        "KEYCLOAK_URL=http://127.0.0.1:1"
})
@AutoConfigureWebTestClient
class GatewayCorsTest {

    private static final String FRONTEND = "http://localhost:5173";
    /** URL absoluta: el procesador CORS compara el origen con el esquema, host y puerto de la petición. */
    private static final String API = "http://localhost:8080/api/v1/preguntas";

    @Autowired
    private WebTestClient client;

    @MockitoBean
    private UserIdentityResolver resolver;

    private WebTestClient.ResponseSpec preflight(String origen, String metodo, String cabeceras) {
        return client.options().uri(API)
                .header(HttpHeaders.ORIGIN, origen)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, metodo)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, cabeceras)
                .exchange();
    }

    @Test
    @DisplayName("El preflight desde el origen del frontend es aceptado")
    void preflightDesdeElFrontendEsAceptado() {
        preflight(FRONTEND, "POST", "authorization,content-type")
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET,POST,PUT,OPTIONS")
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS);
    }

    @Test
    @DisplayName("El preflight desde un origen no permitido es rechazado")
    void preflightDesdeOrigenNoPermitidoEsRechazado() {
        preflight("http://sitio-malicioso.example", "GET", "authorization")
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    @DisplayName("El preflight con un método que el frontend no usa es rechazado")
    void preflightConMetodoNoPermitidoEsRechazado() {
        preflight(FRONTEND, "DELETE", "authorization")
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    @DisplayName("El preflight con una cabecera fuera de la lista es rechazado")
    void preflightConCabeceraNoPermitidaEsRechazado() {
        preflight(FRONTEND, "GET", "x-user-id")
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    @DisplayName("Una petición real desde otro origen es rechazada y no recibe cabeceras CORS")
    void peticionDesdeOrigenNoPermitidoEsRechazada() {
        client.get().uri(API).header(HttpHeaders.ORIGIN, "http://sitio-malicioso.example")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }
}
