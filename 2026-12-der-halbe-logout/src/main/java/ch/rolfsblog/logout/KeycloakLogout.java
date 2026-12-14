package ch.rolfsblog.logout;

import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Ends the SSO session at Keycloak too (RP-initiated logout).
 *
 * <p>The front end logs out with {@code fetch()}. A {@code 302} to Keycloak would be followed
 * invisibly in the background. This handler therefore answers {@code 204} and returns Keycloak's
 * logout address in the header {@code X-Logout-Url}. The front end then navigates there itself.
 *
 * <p>Spring's handler needs the ID token of the logged-in {@link OidcUser}. Without a BFF session
 * (idle timeout, restart without a shared session store) it falls back to {@code "/"} and ends
 * only the local session. This handler sends {@code client_id} instead. Keycloak then asks the
 * user to confirm, but the SSO session still ends.
 *
 * <p>Without an {@code end_session_endpoint}, Spring's handler silently ends only the BFF session.
 * This handler refuses to start instead. The return address comes from the configuration, not from
 * the request, so no HTTP header can change it.
 */
final class KeycloakLogout extends OidcClientInitiatedLogoutSuccessHandler {

    /** The header with Keycloak's logout address. */
    static final String HEADER = "X-Logout-Url";

    private final ClientRegistration keycloak;
    private final String endSessionEndpoint;
    private final String publicBaseUrl;

    /**
     * Creates the handler for the registration {@code keycloak}.
     *
     * @param registrations the client registrations of the application
     * @param publicBaseUrl the public address of the application, without a trailing {@code /}
     * @throws IllegalStateException if the registration has no {@code end_session_endpoint}, or if
     *         {@code publicBaseUrl} is blank or ends with {@code /}
     */
    KeycloakLogout(ClientRegistrationRepository registrations, String publicBaseUrl) {
        super(registrations);
        this.keycloak = Objects.requireNonNull(registrations.findByRegistrationId("keycloak"),
                "Missing OAuth2 client registration: keycloak");
        // "https://app.example.com/" would give "https://app.example.com//", which Keycloak rejects.
        if (publicBaseUrl == null || publicBaseUrl.isBlank() || publicBaseUrl.endsWith("/")) {
            throw new IllegalStateException(
                    "app.public-base-url must be set and must not end with '/': " + publicBaseUrl);
        }
        this.publicBaseUrl = publicBaseUrl;
        // Trap 2: without this check, every logout would silently end only the BFF session.
        Object endpoint = keycloak.getProviderDetails().getConfigurationMetadata().get("end_session_endpoint");
        if (!(endpoint instanceof String url) || url.isBlank()) {
            throw new IllegalStateException("Missing end_session_endpoint: RP-initiated logout is required");
        }
        this.endSessionEndpoint = url;
        // Trap 3: a fixed return address instead of one built from the request and its headers.
        setPostLogoutRedirectUri(publicBaseUrl + "/");
        // fetch() cannot follow a redirect to Keycloak visibly.
        setRedirectStrategy((request, response, logoutUrl) -> {
            response.setHeader(HEADER, logoutUrl);
            response.setStatus(HttpStatus.NO_CONTENT.value());
        });
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) {
        // With an OidcUser, Spring's handler sends its ID token as id_token_hint.
        if (authentication != null && authentication.getPrincipal() instanceof OidcUser) {
            return super.determineTargetUrl(request, response, authentication);
        }
        // No session, no ID token: client_id names the client. Keycloak asks the user to confirm.
        return UriComponentsBuilder.fromUriString(endSessionEndpoint)
                .queryParam("client_id", keycloak.getClientId())
                .queryParam("post_logout_redirect_uri", publicBaseUrl + "/")
                .encode()
                .build()
                .toUriString();
    }
}
