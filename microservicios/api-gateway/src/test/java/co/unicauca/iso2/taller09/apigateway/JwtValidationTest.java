package co.unicauca.iso2.taller09.apigateway;

import co.unicauca.iso2.taller09.apigateway.security.UserIdentityResolver;
import co.unicauca.iso2.taller09.common.dto.UserDTO;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Validación real de los JWT (sin {@code mockJwt}): el gateway descarga las llaves públicas de un
 * JWKS local que hace las veces de Keycloak y comprueba firma RS256, emisor, vigencia y que el
 * token sea del cliente esperado ({@code azp} o {@code aud}). Los servicios de destino no están
 * levantados (puerto 1): un token aceptado termina en un error de conexión, nunca en 401.
 */
@SpringBootTest(properties = {
        "QUESTION_SERVICE_ROUTE=http://127.0.0.1:1",
        "USER_SERVICE_URL=http://127.0.0.1:1",
        "KEYCLOAK_URL=http://127.0.0.1:1",
        "KEYCLOAK_ISSUER=" + JwtValidationTest.EMISOR
})
@AutoConfigureWebTestClient
class JwtValidationTest {

    static final String EMISOR = "http://keycloak.test/realms/banco-preguntas";
    private static final String CLIENTE = "banco-preguntas-frontend";

    private static final RSAKey LLAVE = generarLlave("llave-keycloak");
    private static final RSAKey LLAVE_AJENA = generarLlave("llave-keycloak");
    private static final HttpServer JWKS = publicarJwks();

    @Autowired
    private WebTestClient client;

    @MockitoBean
    private UserIdentityResolver resolver;

    private static RSAKey generarLlave(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Servidor HTTP mínimo del JDK que publica la llave pública, como el endpoint "certs" de Keycloak. */
    private static HttpServer publicarJwks() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] jwks = new JWKSet(LLAVE.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/certs", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                exchange.getResponseBody().write(jwks);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void llavesDeKeycloak(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/certs");
    }

    @AfterAll
    static void detenerJwks() {
        JWKS.stop(0);
    }

    @BeforeEach
    void perfilLocal() {
        when(resolver.resolve(any())).thenReturn(Mono.just(new UserDTO(2L, "autor1", "Autor", "a@unicauca.edu.co", List.of())));
    }

    /** Claims de un token de acceso de Keycloak válido; cada prueba altera lo que quiere comprobar. */
    private static JWTClaimsSet.Builder claims() {
        Instant ahora = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(EMISOR)
                .subject("5f0c2d0e-autor1")
                .claim("azp", CLIENTE)
                .claim("preferred_username", "autor1")
                .claim("realm_access", Map.of("roles", List.of("AUTOR")))
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plusSeconds(300)));
    }

    private static String token(Consumer<JWTClaimsSet.Builder> cambios) {
        return firmar(JWSAlgorithm.RS256, LLAVE, cambios);
    }

    private static String firmar(JWSAlgorithm algoritmo, RSAKey llave, Consumer<JWTClaimsSet.Builder> cambios) {
        try {
            JWTClaimsSet.Builder builder = claims();
            cambios.accept(builder);
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(algoritmo).keyID(llave.getKeyID()).build(), builder.build());
            jwt.sign(new RSASSASigner(llave));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private WebTestClient.ResponseSpec consultarPreguntas(String token) {
        return client.get().uri("/api/v1/preguntas").header("Authorization", "Bearer " + token).exchange();
    }

    private static void aceptado(int status) {
        assertTrue(status != 401 && status != 403, "El token debía ser aceptado, respondió " + status);
    }

    @Test
    @DisplayName("Un token RS256 del cliente esperado (azp) es aceptado")
    void tokenDelClienteEsperadoEsAceptado() {
        consultarPreguntas(token(c -> { })).expectStatus().value(JwtValidationTest::aceptado);
    }

    @Test
    @DisplayName("Un token sin azp pero con la audiencia esperada es aceptado")
    void tokenConAudienciaEsperadaEsAceptado() {
        consultarPreguntas(token(c -> c.claim("azp", null).audience(List.of("account", CLIENTE))))
                .expectStatus().value(JwtValidationTest::aceptado);
    }

    @Test
    @DisplayName("Un token del mismo realm emitido para otro cliente responde 401")
    void tokenDeOtroClienteRespondeNoAutenticado() {
        consultarPreguntas(token(c -> c.claim("azp", "otra-aplicacion").audience("otra-aplicacion")))
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.error").isEqualTo("UNAUTHORIZED");
    }

    @Test
    @DisplayName("Un token sin azp ni aud responde 401")
    void tokenSinClienteRespondeNoAutenticado() {
        consultarPreguntas(token(c -> c.claim("azp", null))).expectStatus().isUnauthorized();
    }

    @Test
    @DisplayName("Un token firmado con un algoritmo distinto de RS256 responde 401")
    void tokenConOtroAlgoritmoRespondeNoAutenticado() throws JOSEException {
        consultarPreguntas(firmar(JWSAlgorithm.RS512, LLAVE, c -> { })).expectStatus().isUnauthorized();
        consultarPreguntas(firmar(JWSAlgorithm.PS256, LLAVE, c -> { })).expectStatus().isUnauthorized();

        // Confusión de algoritmo: HS256 usando la llave pública como secreto compartido
        SignedJWT hs256 = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(LLAVE.getKeyID()).build(),
                claims().build());
        hs256.sign(new MACSigner(LLAVE.toRSAPublicKey().getEncoded()));
        consultarPreguntas(hs256.serialize()).expectStatus().isUnauthorized();
    }

    @Test
    @DisplayName("Un token firmado con una llave que no es la de Keycloak responde 401")
    void tokenConFirmaAjenaRespondeNoAutenticado() {
        consultarPreguntas(firmar(JWSAlgorithm.RS256, LLAVE_AJENA, c -> { })).expectStatus().isUnauthorized();
    }

    @Test
    @DisplayName("Un token de otro emisor responde 401")
    void tokenDeOtroEmisorRespondeNoAutenticado() {
        consultarPreguntas(token(c -> c.issuer("http://otro-keycloak.test/realms/banco-preguntas")))
                .expectStatus().isUnauthorized();
    }

    @Test
    @DisplayName("Un token vencido responde 401")
    void tokenVencidoRespondeNoAutenticado() {
        Instant ayer = Instant.now().minusSeconds(86_400);
        consultarPreguntas(token(c -> c.issueTime(Date.from(ayer)).expirationTime(Date.from(ayer.plusSeconds(300)))))
                .expectStatus().isUnauthorized();
    }
}
