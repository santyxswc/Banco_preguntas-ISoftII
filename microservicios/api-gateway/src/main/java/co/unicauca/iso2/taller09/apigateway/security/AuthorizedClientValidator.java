package co.unicauca.iso2.taller09.apigateway.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Valida que el JWT haya sido emitido <b>para esta aplicación</b>: exige que el cliente que lo
 * pidió ({@code azp}, <i>authorized party</i>) o alguna de sus audiencias ({@code aud}) sea uno de
 * los clientes esperados. Sin esta comprobación, un token válido del mismo realm de Keycloak pero
 * obtenido por otro cliente serviría para entrar a la API (confusión de audiencia).
 * <p>
 * Keycloak no incluye {@code aud} en los tokens del cliente público {@code banco-preguntas-frontend},
 * pero sí {@code azp}; por eso se aceptan ambos claims.
 * <p>
 * Patrón GoF <b>Strategy</b>: es una estrategia de validación más de {@link OAuth2TokenValidator},
 * que Spring Security compone (patrón <b>Composite</b>, {@code DelegatingOAuth2TokenValidator})
 * con las de emisor y vigencia.
 */
public class AuthorizedClientValidator implements OAuth2TokenValidator<Jwt> {

    static final String AUTHORIZED_PARTY = "azp";

    private static final OAuth2Error CLIENTE_NO_AUTORIZADO = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
            "El token no fue emitido para esta aplicación (azp/aud no esperado).", null);

    private final Set<String> allowedClients;

    public AuthorizedClientValidator(Collection<String> allowedClients) {
        this.allowedClients = allowedClients == null ? Set.of() : Set.copyOf(allowedClients);
        if (this.allowedClients.isEmpty()) {
            throw new IllegalArgumentException("Debe configurarse al menos un cliente autorizado (keycloak.client-id)");
        }
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String authorizedParty = jwt.getClaimAsString(AUTHORIZED_PARTY);
        if (authorizedParty != null && allowedClients.contains(authorizedParty)) {
            return OAuth2TokenValidatorResult.success();
        }
        List<String> audience = jwt.getAudience();
        if (audience != null && audience.stream().anyMatch(allowedClients::contains)) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(CLIENTE_NO_AUTORIZADO);
    }
}
