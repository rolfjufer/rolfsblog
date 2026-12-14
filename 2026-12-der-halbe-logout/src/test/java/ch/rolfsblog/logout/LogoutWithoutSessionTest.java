package ch.rolfsblog.logout;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The BFF session is gone, but the page still offers "Abmelden". The request carries only what
 * the browser still has: the cookie XSRF-TOKEN and the header copied from it.
 *
 * <p>The test runs against a real Tomcat. MockMvc with its CSRF support answers {@code 403} here,
 * the real server {@code 204}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
// The return address is app.public-base-url from application.yml, not the address of this request.
class LogoutWithoutSessionTest {

    @LocalServerPort
    int port;

    @Test
    void theCsrfCookieOutlivesTheSessionAndTheLogoutStillReachesKeycloak() throws Exception {
        String app = "http://localhost:" + port;
        HttpResponse<Void> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(
                    HttpRequest.newBuilder(URI.create(app + "/logout"))
                            .header("Cookie", "XSRF-TOKEN=token-from-the-cookie")
                            .header("X-XSRF-TOKEN", "token-from-the-cookie")
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
        }

        assertThat(response.statusCode())
                .as("a CSRF token stored in the session would end here with 403")
                .isEqualTo(204);
        assertThat(response.headers().firstValue(KeycloakLogout.HEADER).orElseThrow())
                .startsWith(KeycloakRegistration.REALM + "/protocol/openid-connect/logout?")
                .contains("client_id=" + KeycloakRegistration.CLIENT_ID, "post_logout_redirect_uri=http://localhost:8091/")
                .doesNotContain("id_token_hint");
    }
}
