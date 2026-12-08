package ch.rolfsblog.logout;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/**
 * The client registration for Keycloak, written out in Java.
 *
 * <p>With {@code issuer-uri}, Spring Boot reads Keycloak's discovery document at startup and
 * finds the {@code end_session_endpoint} there. This application starts without Keycloak, so the
 * registration names every endpoint itself. Without {@code providerConfigurationMetadata}, the
 * {@code end_session_endpoint} would be missing, and the logout would silently end only the BFF
 * session (trap 2 in the blog post).
 */
@Configuration
class KeycloakRegistration {

    /** The realm of the demo, as {@code compose.yaml} starts it. */
    static final String REALM = "http://localhost:8080/realms/eduplanner";

    /** The client in the realm export {@code keycloak/import/realm-eduplanner.json}. */
    static final String CLIENT_ID = "eduplanner-bff";

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(
            @Value("${keycloak.realm:" + REALM + "}") String realm) {
        String endpoints = realm + "/protocol/openid-connect";
        return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("keycloak")
                .clientId(CLIENT_ID)
                // Demo value. Real projects read the secret from the environment.
                .clientSecret("eduplanner-bff-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .issuerUri(realm)
                .authorizationUri(endpoints + "/auth")
                .tokenUri(endpoints + "/token")
                .jwkSetUri(endpoints + "/certs")
                .userInfoUri(endpoints + "/userinfo")
                .userNameAttributeName("preferred_username")
                .providerConfigurationMetadata(Map.of("end_session_endpoint", endpoints + "/logout"))
                .build());
    }
}
