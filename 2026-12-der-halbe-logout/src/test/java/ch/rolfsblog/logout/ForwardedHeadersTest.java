package ch.rolfsblog.logout;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Trap 3: behind a reverse proxy, the request carries the internal address of the BFF. Keycloak
 * does not know it as post_logout_redirect_uri and answers {@code 400}. The return address
 * therefore comes from {@code app.public-base-url}, not from the request or its forwarded headers.
 */
class ForwardedHeadersTest {

    private static final String PUBLIC_BASE_URL = "https://kurse.example.com";

    /** The test client (127.0.0.1) plays the known proxy: Tomcat applies its headers. */
    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
            "app.public-base-url=" + PUBLIC_BASE_URL,
            "server.forward-headers-strategy=native",
            "server.tomcat.remoteip.internal-proxies=127\\\\.0\\\\.0\\\\.1",
            "server.tomcat.remoteip.protocol-header=X-Forwarded-Proto"})
    class FromTheKnownProxy {

        @LocalServerPort
        int port;

        @Test
        void theLogoutReturnsToTheConfiguredAddress() throws Exception {
            assertThat(logoutUrl(port, "proxy.example.com"))
                    .contains("post_logout_redirect_uri=" + PUBLIC_BASE_URL + "/")
                    .doesNotContain("proxy.example.com", "127.0.0.1");
        }
    }

    /** No proxy and no evaluation of forwarded headers: the request alone would give 127.0.0.1. */
    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
            "app.public-base-url=" + PUBLIC_BASE_URL,
            "server.forward-headers-strategy=none"})
    class WithoutForwardedHeaders {

        @LocalServerPort
        int port;

        @Test
        void theLogoutReturnsToTheConfiguredAddress() throws Exception {
            assertThat(logoutUrl(port, "evil.example.com"))
                    .contains("post_logout_redirect_uri=" + PUBLIC_BASE_URL + "/")
                    .doesNotContain("evil.example.com", "127.0.0.1");
        }
    }

    /** A logout without a session: the handler sends client_id and the return address. */
    private static String logoutUrl(int port, String forwardedHost) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/logout"))
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", forwardedHost)
                .header("Cookie", "XSRF-TOKEN=token-from-the-cookie")
                .header("X-XSRF-TOKEN", "token-from-the-cookie")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            return response.headers().firstValue(KeycloakLogout.HEADER).orElseThrow();
        }
    }
}
