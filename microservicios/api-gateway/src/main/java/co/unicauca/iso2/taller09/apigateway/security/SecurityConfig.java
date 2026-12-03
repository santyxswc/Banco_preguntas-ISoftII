package co.unicauca.iso2.taller09.apigateway.security;

import co.unicauca.iso2.taller09.common.enums.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.header.ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy;
import org.springframework.security.web.server.header.XFrameOptionsServerHttpHeadersWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Seguridad del punto de entrada (RNF #1): el api-gateway es el <b>Resource Server OAuth2</b>
 * del sistema. Valida cada JWT contra las llaves públicas (JWKS) de Keycloak y aplica la
 * autorización por rol antes de enrutar la petición a un microservicio.
 * <p>
 * Reglas:
 * <ul>
 *   <li>Públicas: obtener el token ({@code /api/v1/auth/**}), Swagger y la sonda de salud.</li>
 *   <li>AUTOR: crear, editar y enviar preguntas a revisión (HU-01, HU-02, HU-03, HU-06).</li>
 *   <li>ADMINISTRADOR: asignar revisores, consultar usuarios y forzar transiciones (HU-04).</li>
 *   <li>REVISOR: listar sus preguntas asignadas y evaluarlas (HU-05).</li>
 *   <li>Cualquier otra ruta exige un token válido.</li>
 * </ul>
 * Sin token el gateway responde 401 y con un rol insuficiente 403, ambos en JSON.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    private static final String ADMINISTRADOR = Role.ADMINISTRADOR.name();
    private static final String AUTOR = Role.AUTOR.name();
    private static final String REVISOR = Role.REVISOR.name();

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
                // CSRF desactivado A PROPÓSITO (alerta CodeQL java/spring-disabled-csrf-protection: falso positivo
                // aceptado). Un ataque CSRF necesita que el navegador adjunte la credencial por sí solo, y eso
                // solo ocurre con cookies de sesión o HTTP Basic. Este gateway es una API sin estado: no crea
                // sesión ni cookies, httpBasic y formLogin están deshabilitados y la única credencial es el JWT
                // que el frontend envía explícitamente en la cabecera Authorization: Bearer; una página ajena no
                // puede leerlo ni añadirlo, y CORS no habilita credenciales (allowCredentials=false).
                // Activar CSRF no añadiría protección y rompería a los clientes que no son navegadores (Postman,
                // k6, scripts). Si algún día se guardara el token en una cookie, habría que reactivarlo.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                // Cabeceras de seguridad explícitas (no se depende de los valores por defecto del framework)
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())                 // X-Content-Type-Options: nosniff
                        .frameOptions(frame -> frame.mode(XFrameOptionsServerHttpHeadersWriter.Mode.DENY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .cache(Customizer.withDefaults())                              // Cache-Control: no-store
                        .writer(new ContentSecurityPolicyWriter()))                    // CSP según la ruta
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        .pathMatchers("/api/v1/auth/**").permitAll()
                        .pathMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/webjars/**",
                                "/docs/**", "/actuator/health/**", "/actuator/info").permitAll()

                        .pathMatchers(HttpMethod.POST, "/api/v1/preguntas").hasRole(AUTOR)
                        .pathMatchers(HttpMethod.PUT, "/api/v1/preguntas/*").hasRole(AUTOR)
                        .pathMatchers(HttpMethod.POST, "/api/v1/preguntas/*/submit-review").hasRole(AUTOR)

                        .pathMatchers("/api/v1/asignaciones", "/api/v1/asignaciones/**").hasRole(ADMINISTRADOR)
                        .pathMatchers(HttpMethod.GET, "/api/v1/usuarios/me").authenticated()
                        .pathMatchers("/api/v1/usuarios", "/api/v1/usuarios/**").hasRole(ADMINISTRADOR)
                        .pathMatchers(HttpMethod.POST, "/api/v1/ciclo-vida/**").hasRole(ADMINISTRADOR)
                        .pathMatchers("/actuator/**").hasRole(ADMINISTRADOR)

                        .pathMatchers(HttpMethod.GET, "/api/v1/revisiones/asignadas").hasRole(REVISOR)
                        .pathMatchers(HttpMethod.POST, "/api/v1/revisiones/evaluar").hasRole(REVISOR)

                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new KeycloakJwtAuthenticationConverter()))
                        .authenticationEntryPoint(unauthorized())
                        .accessDeniedHandler(forbidden()))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(unauthorized())
                        .accessDeniedHandler(forbidden()))
                .build();
    }

    /**
     * Decodificador de los JWT de Keycloak. Además de la firma contra las llaves públicas (JWKS):
     * <ul>
     *   <li>solo acepta <b>RS256</b>: un token firmado con otro algoritmo (o con {@code none}) se rechaza;</li>
     *   <li>valida el emisor ({@code iss}) y la vigencia ({@code exp}, {@code nbf});</li>
     *   <li>exige que el token sea de un cliente esperado ({@code azp} o {@code aud}), configurable con
     *       {@code keycloak.client-id} (varios separados por comas).</li>
     * </ul>
     * Las llaves se descargan en la primera petición, así el gateway arranca aunque Keycloak tarde.
     */
    @Bean
    public ReactiveJwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${keycloak.issuer}") String issuer,
            @Value("${keycloak.client-id:banco-preguntas-frontend}") String clientIds) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new AuthorizedClientValidator(csv(clientIds))));
        return decoder;
    }

    /**
     * CORS en la cadena de seguridad para que las respuestas 401 y 403 también lleguen al navegador.
     * Solo se aceptan los orígenes, métodos y cabeceras configurados en {@code gateway.cors.*}
     * (por defecto el frontend en {@code http://localhost:5173}); un preflight que pida otro origen,
     * método o cabecera se rechaza con 403.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${gateway.cors.allowed-origins:http://localhost:5173}") String origins,
            @Value("${gateway.cors.allowed-methods:GET,POST,PUT,OPTIONS}") String methods,
            @Value("${gateway.cors.allowed-headers:Authorization,Content-Type}") String headers) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(csv(origins));
        configuration.setAllowedMethods(csv(methods));
        configuration.setAllowedHeaders(csv(headers));
        // El token viaja en la cabecera Authorization, no en cookies: no se habilitan credenciales
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(Duration.ofMinutes(30));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private static List<String> csv(String values) {
        return Arrays.stream(values.split(",")).map(String::trim).filter(value -> !value.isEmpty()).toList();
    }

    /** 401: deja el evento en el registro de auditoría (sin el token) y responde en JSON. */
    private static ServerAuthenticationEntryPoint unauthorized() {
        return (exchange, e) -> {
            SecurityAuditLogger.rejected(exchange, "AUTENTICACION_FALLIDA", HttpStatus.UNAUTHORIZED, null);
            return writeError(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Debe iniciar sesión: falta el token JWT o no es válido.");
        };
    }

    /** 403: registra quién intentó la operación sin tener el rol y responde en JSON. */
    private static ServerAccessDeniedHandler forbidden() {
        return (exchange, e) -> exchange.getPrincipal()
                .map(Principal::getName)
                .defaultIfEmpty("")
                .doOnNext(usuario -> SecurityAuditLogger.rejected(exchange, "ACCESO_DENEGADO",
                        HttpStatus.FORBIDDEN, usuario))
                .then(writeError(exchange, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Su rol no tiene permiso para realizar esta operación."));
    }

    private static Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"error\":\"" + code + "\",\"message\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }
}
