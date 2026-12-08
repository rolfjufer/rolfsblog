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
 * Trap 3: behind a reverse proxy, {@code {baseUrl}} must be the public address. Otherwise Keycloak
 * does not know the post_logout_redirect_uri and answers {@code 400}. The BFF may trust the
 * forwarded headers only if they come from its own proxy.
 */
class ForwardedHeadersTest {

    /** The test client (127.0.0.1) plays the known proxy. */
    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
            "server.forward-headers-strategy=native",
            "server.tomcat.remoteip.internal-proxies=127\\\\.0\\\\.0\\\\.1",
            "server.tomcat.remoteip.protocol-header=X-Forwarded-Proto"})
    class FromTheKnownProxy {

        @LocalServerPort
        int port;

        @Test
        void theLogoutReturnsToThePublicAddress() throws Exception {
            assertThat(logoutUrl(port)).contains("post_logout_redirect_uri=https://kurse.example.com/");
        }
    }

    /** The same client, but the proxy network is another one: these headers are forged. */
    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
            "server.forward-headers-strategy=native",
            "server.tomcat.remoteip.internal-proxies=10\\\\.0\\\\.\\\\d{1,3}\\\\.\\\\d{1,3}",
            "server.tomcat.remoteip.protocol-header=X-Forwarded-Proto"})
    class FromAnyoneElse {

        @LocalServerPort
        int port;

        @Test
        void forgedHeadersAreIgnored() throws Exception {
            assertThat(logoutUrl(port)).contains("post_logout_redirect_uri=http://127.0.0.1:" + port + "/");
        }
    }

    /** A logout without a session, so the handler builds the return address from the request. */
    private static String logoutUrl(int port) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/logout"))
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "kurse.example.com")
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
