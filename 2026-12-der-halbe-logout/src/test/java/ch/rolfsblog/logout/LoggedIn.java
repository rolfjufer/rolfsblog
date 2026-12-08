package ch.rolfsblog.logout;

import java.time.Duration;
import java.time.Instant;

import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

/** Alice after a login at Keycloak, without a code flow: {@code oidcLogin()} sets the context directly. */
final class LoggedIn {

    /** The value of Alice's ID token; the handler sends it as {@code id_token_hint}. */
    static final String ID_TOKEN = "eyJhbGciOiJSUzI1NiJ9.alice-id-token.sig";

    private LoggedIn() {
    }

    /**
     * Alice, logged in just now.
     *
     * @param registrations the client registrations of the application
     * @return the request post processor
     */
    static OidcLoginRequestPostProcessor alice(ClientRegistrationRepository registrations) {
        return aliceLoggedInAgo(registrations, Duration.ZERO);
    }

    /**
     * Alice, logged in some time ago.
     *
     * @param registrations the client registrations of the application
     * @param age the time since the login
     * @return the request post processor
     */
    static OidcLoginRequestPostProcessor aliceLoggedInAgo(ClientRegistrationRepository registrations,
            Duration age) {
        Instant login = Instant.now().minus(age);
        return oidcLogin()
                .clientRegistration(registrations.findByRegistrationId("keycloak"))
                .idToken(token -> token
                        .tokenValue(ID_TOKEN)
                        .issuer(KeycloakRegistration.REALM)
                        .issuedAt(login)
                        .expiresAt(login.plus(Duration.ofMinutes(5)))
                        .claim("preferred_username", "alice")
                        .claim("email", "alice@example.com"));
    }
}
