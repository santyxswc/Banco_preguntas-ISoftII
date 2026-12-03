package co.unicauca.iso2.taller09.apigateway;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.unicauca.iso2.taller09.apigateway.security.SecurityAuditLogger;
import co.unicauca.iso2.taller09.apigateway.security.UserIdentityResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.net.InetSocketAddress;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

/**
 * Registro de auditoría de seguridad: cada 401 y cada 403 dejan un evento WARN en el logger
 * {@code AUDITORIA_SEGURIDAD} con método, ruta, usuario e IP, sin el token y sin permitir que
 * un valor del cliente inyecte líneas falsas en el log.
 */
@SpringBootTest(properties = {
        "QUESTION_SERVICE_ROUTE=http://127.0.0.1:1",
        "USER_SERVICE_URL=http://127.0.0.1:1",
        "KEYCLOAK_URL=http://127.0.0.1:1"
})
@AutoConfigureWebTestClient
class SecurityAuditLoggerTest {

    @Autowired
    private WebTestClient client;

    @MockitoBean
    private UserIdentityResolver resolver;

    private final Logger auditoria = (Logger) LoggerFactory.getLogger(SecurityAuditLogger.LOGGER_NAME);
    private final ListAppender<ILoggingEvent> eventos = new ListAppender<>();

    @BeforeEach
    void capturarEventos() {
        eventos.start();
        auditoria.addAppender(eventos);
    }

    @AfterEach
    void soltarEventos() {
        auditoria.detachAppender(eventos);
    }

    private String unicoEvento() {
        assertEquals(1, eventos.list.size(), "Se esperaba exactamente un evento de auditoría");
        ILoggingEvent evento = eventos.list.get(0);
        assertEquals(Level.WARN, evento.getLevel());
        return evento.getFormattedMessage();
    }

    @Test
    @DisplayName("Un 401 sin token queda registrado con método y ruta")
    void sinTokenRegistraAutenticacionFallida() {
        client.get().uri("/api/v1/preguntas?filtro=secreto").exchange().expectStatus().isUnauthorized();

        String evento = unicoEvento();
        assertTrue(evento.contains("evento=AUTENTICACION_FALLIDA"), evento);
        assertTrue(evento.contains("estado=401"), evento);
        assertTrue(evento.contains("metodo=GET"), evento);
        assertTrue(evento.contains("ruta=\"/api/v1/preguntas\""), evento);
        assertTrue(evento.contains("usuario=\"anonimo\""), evento);
        assertTrue(evento.contains("ip="), evento);
        assertTrue(evento.contains("credencial=ausente"), evento);
        assertFalse(evento.contains("secreto"), "La cadena de consulta no debe registrarse");
    }

    @Test
    @DisplayName("Un token inválido se registra sin escribir el token")
    void tokenInvalidoNoSeEscribeEnElRegistro() {
        client.get().uri("/api/v1/preguntas").header("Authorization", "Bearer token-secreto-123").exchange()
                .expectStatus().isUnauthorized();

        String evento = unicoEvento();
        assertTrue(evento.contains("evento=AUTENTICACION_FALLIDA"), evento);
        assertTrue(evento.contains("credencial=bearer"), evento);
        assertFalse(evento.contains("token-secreto-123"), "El token nunca debe aparecer en el registro");
    }

    @Test
    @DisplayName("Un 403 queda registrado con el usuario que intentó la operación")
    void rolInsuficienteRegistraAccesoDenegado() {
        client.mutateWith(mockJwt().jwt(jwt -> jwt.subject("revisor1"))
                        .authorities(List.of(new SimpleGrantedAuthority("ROLE_REVISOR"))))
                .post().uri("/api/v1/preguntas").contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isForbidden();

        String evento = unicoEvento();
        assertTrue(evento.contains("evento=ACCESO_DENEGADO"), evento);
        assertTrue(evento.contains("estado=403"), evento);
        assertTrue(evento.contains("metodo=POST"), evento);
        assertTrue(evento.contains("ruta=\"/api/v1/preguntas\""), evento);
        assertTrue(evento.contains("usuario=\"revisor1\""), evento);
    }

    @Test
    @DisplayName("Una petición autorizada no genera eventos de auditoría")
    void peticionPublicaNoGeneraEventos() {
        client.get().uri("/v3/api-docs/swagger-config").exchange().expectStatus().isOk();

        assertTrue(eventos.list.isEmpty());
    }

    @Test
    @DisplayName("Los saltos de línea y caracteres de control se neutralizan (sin inyección de log)")
    void neutralizaSaltosDeLineaYCaracteresDeControl() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/preguntas")
                .remoteAddress(new InetSocketAddress("203.0.113.7", 40000)));

        SecurityAuditLogger.rejected(exchange, "ACCESO_DENEGADO", HttpStatus.FORBIDDEN,
                "mallory\r\n2026-01-01 WARN evento=ACCESO_CONCEDIDO usuario=admin\u001B[31m\t\u2028x");

        String evento = unicoEvento();
        assertFalse(evento.contains("\n"), "No debe quedar ningún salto de línea");
        assertFalse(evento.contains("\r"));
        assertFalse(evento.contains("\u001B"));
        assertFalse(evento.contains("\t"));
        assertFalse(evento.contains("\u2028"));
        assertTrue(evento.contains("usuario=\"mallory__2026-01-01 WARN"), evento);
        assertTrue(evento.contains("ip=203.0.113.7"), evento);
    }

    @Test
    @DisplayName("Un valor del cliente no puede cerrar las comillas para simular otros campos")
    void neutralizaComillasParaNoSimularCampos() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/preguntas"));

        SecurityAuditLogger.rejected(exchange, "ACCESO_DENEGADO", HttpStatus.FORBIDDEN, "mallory\" ip=10.0.0.1 x=\"");

        String evento = unicoEvento();
        assertTrue(evento.contains("usuario=\"mallory_ ip=10.0.0.1 x=_\""), evento);
        assertTrue(evento.contains("ip=desconocida"), evento);
    }
}
