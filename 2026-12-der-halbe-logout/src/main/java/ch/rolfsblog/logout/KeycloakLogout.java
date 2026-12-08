package ch.rolfsblog.logout;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.util.UrlUtils;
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
 */
final class KeycloakLogout extends OidcClientInitiatedLogoutSuccessHandler {

    /** The header with Keycloak's logout address. */
    static final String HEADER = "X-Logout-Url";

    private static final Logger LOG = LoggerFactory.getLogger(KeycloakLogout.class);

    private final ClientRegistration keycloak;

    /**
     * Creates the handler for the registration {@code keycloak}.
     *
     * @param registrations the client registrations of the application
     */
    KeycloakLogout(ClientRegistrationRepository registrations) {
        super(registrations);
        this.keycloak = registrations.findByRegistrationId("keycloak");
        if (endSessionEndpoint() == null) {
            // Spring's handler falls back to "/" without an error: the logout looks fine in the browser.
            LOG.warn("No end_session_endpoint for registration 'keycloak': logout ends only the BFF session");
        }
        setPostLogoutRedirectUri("{baseUrl}/");
        // fetch() cannot follow a redirect to Keycloak visibly.
        setRedirectStrategy((request, response, url) -> {
            response.setHeader(HEADER, url);
            response.setStatus(HttpStatus.NO_CONTENT.value());
        });
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) {
        Object endSession = endSessionEndpoint();
        // The same condition as Spring's handler: with an OidcUser, it sends id_token_hint.
        if ((authentication != null && authentication.getPrincipal() instanceof OidcUser) || endSession == null) {
            return super.determineTargetUrl(request, response, authentication);
        }
        // No session, no ID token: client_id names the client.
        return UriComponentsBuilder.fromUriString(endSession.toString())
                .queryParam("client_id", keycloak.getClientId())
                .queryParam("post_logout_redirect_uri", baseUrl(request) + "/")
                .encode()
                .build()
                .toUriString();
    }

    private Object endSessionEndpoint() {
        return keycloak.getProviderDetails().getConfigurationMetadata().get("end_session_endpoint");
    }

    /** Scheme, host, port and context path of the request, like Spring's placeholder {@code {baseUrl}}. */
    private static String baseUrl(HttpServletRequest request) {
        return UriComponentsBuilder.fromUriString(UrlUtils.buildFullRequestUrl(request))
                .replacePath(request.getContextPath())
                .replaceQuery(null)
                .fragment(null)
                .build()
                .toUriString();
    }
}
