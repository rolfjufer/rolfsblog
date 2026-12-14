package ch.rolfsblog.logout;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A logout from the BFF must also end the SSO session at Keycloak. */
@SpringBootTest
@AutoConfigureMockMvc
class LogoutTest {

    private static final String END_SESSION = KeycloakRegistration.REALM + "/protocol/openid-connect/logout?";

    /** The value of {@code app.public-base-url} in {@code application.yml}. */
    private static final String PUBLIC_BASE_URL = "http://localhost:8091";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ClientRegistrationRepository registrations;

    @Autowired
    OAuth2AuthorizedClientService authorizedClients;

    @Test
    void logoutAlsoEndsTheKeycloakSession() throws Exception {
        MockHttpServletResponse response = mockMvc
                .perform(post("/logout").with(LoggedIn.alice(registrations)).with(csrf()))
                .andReturn().getResponse();

        assertThat(response.getHeader(KeycloakLogout.HEADER))
                .withFailMessage("Logout ends only the BFF session; "
                        + "the next login would succeed without a password. Got: %s",
                        response.getHeader(KeycloakLogout.HEADER))
                .startsWith(END_SESSION)
                .contains("post_logout_redirect_uri=" + PUBLIC_BASE_URL + "/", "id_token_hint=" + LoggedIn.ID_TOKEN);
    }

    @Test
    void theFrontEndGetsTheLogoutUrlInsteadOfARedirect() throws Exception {
        // fetch() would follow a 302 to Keycloak invisibly.
        mockMvc.perform(post("/logout").with(LoggedIn.alice(registrations)).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void logoutNeedsTheCsrfToken() throws Exception {
        mockMvc.perform(post("/logout").with(LoggedIn.alice(registrations)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aGetRequestDoesNotLogOut() throws Exception {
        // Trap 1: a foreign page can trigger a GET with the session cookie.
        // With CSRF protection on, the LogoutFilter matches POST /logout only.
        MockHttpSession session = new MockHttpSession();
        MockHttpServletResponse response = mockMvc
                .perform(get("/logout").session(session).with(LoggedIn.alice(registrations)))
                .andReturn().getResponse();

        assertThat(response.getHeader(KeycloakLogout.HEADER)).as("logout URL after GET /logout").isNull();
        assertThat(session.isInvalid()).as("session invalidated by GET /logout").isFalse();
    }

    @Test
    void withoutEndSessionEndpointSpringsHandlerSilentlyStaysLocal() {
        // Trap 2: the registration lacks end_session_endpoint. Spring's handler does not fail,
        // it falls back to "/". Only the BFF session ends.
        ClientRegistration withoutEndpoint = ClientRegistration
                .withClientRegistration(registrations.findByRegistrationId("keycloak"))
                .providerConfigurationMetadata(Map.of())
                .build();
        OidcClientInitiatedLogoutSuccessHandler handler = new OidcClientInitiatedLogoutSuccessHandler(
                new InMemoryClientRegistrationRepository(withoutEndpoint));
        handler.setPostLogoutRedirectUri("{baseUrl}/");
        MockHttpServletResponse response = new MockHttpServletResponse();

        try {
            handler.onLogoutSuccess(new MockHttpServletRequest("POST", "/logout"), response, alice());
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }

        assertThat(response.getRedirectedUrl()).isEqualTo("/");
    }

    @Test
    void withoutEndSessionEndpointKeycloakLogoutRefusesToStart() {
        // Trap 2, closed: the application does not start instead of logging out halfway.
        for (Map<String, Object> metadata : List.<Map<String, Object>>of(
                Map.of(), Map.of("end_session_endpoint", " "), Map.of("end_session_endpoint", 42))) {
            ClientRegistration broken = ClientRegistration
                    .withClientRegistration(registrations.findByRegistrationId("keycloak"))
                    .providerConfigurationMetadata(metadata)
                    .build();
            assertThatThrownBy(() -> new KeycloakLogout(
                    new InMemoryClientRegistrationRepository(broken), PUBLIC_BASE_URL))
                    .as("end_session_endpoint in %s", metadata)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("end_session_endpoint");
        }
    }

    @Test
    void aPublicBaseUrlWithTrailingSlashOrBlankRefusesToStart() {
        // Keycloak compares the post_logout_redirect_uri exactly: ".../" + "/" would end with 400.
        for (String baseUrl : new String[] {PUBLIC_BASE_URL + "/", "", " ", null}) {
            assertThatThrownBy(() -> new KeycloakLogout(registrations, baseUrl))
                    .as("app.public-base-url=%s", baseUrl)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("app.public-base-url");
        }
    }

    @Test
    void withoutRegistrationKeycloakLogoutRefusesToStart() {
        ClientRegistration other = ClientRegistration
                .withClientRegistration(registrations.findByRegistrationId("keycloak"))
                .registrationId("other")
                .build();
        assertThatThrownBy(() -> new KeycloakLogout(
                new InMemoryClientRegistrationRepository(other), PUBLIC_BASE_URL))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("keycloak");
    }

    @Test
    void logoutRemovesTheStoredTokens() throws Exception {
        // Spring Boot keeps the tokens in an in-memory map, not in the session.
        OAuth2AuthenticationToken alice = alice();
        OAuth2AccessToken accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                "alice-access-token", Instant.now(), Instant.now().plusSeconds(300));
        authorizedClients.saveAuthorizedClient(
                new OAuth2AuthorizedClient(registrations.findByRegistrationId("keycloak"), "alice", accessToken),
                alice);

        mockMvc.perform(post("/logout").with(authentication(alice)).with(csrf()))
                .andExpect(status().isNoContent());

        OAuth2AuthorizedClient left = authorizedClients.loadAuthorizedClient("keycloak", "alice");
        assertThat(left).as("tokens of alice after the logout").isNull();
    }

    private static OAuth2AuthenticationToken alice() {
        OidcIdToken idToken = OidcIdToken.withTokenValue(LoggedIn.ID_TOKEN)
                .subject("alice-id")
                .claim("preferred_username", "alice")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        DefaultOidcUser user = new DefaultOidcUser(List.of(), idToken, "preferred_username");
        return new OAuth2AuthenticationToken(user, List.of(), "keycloak");
    }
}
