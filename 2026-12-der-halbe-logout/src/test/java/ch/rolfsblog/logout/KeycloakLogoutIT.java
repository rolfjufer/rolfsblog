package ch.rolfsblog.logout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The story from the blog post against a real Keycloak: Alice logs out, Bob logs in on the same
 * computer. Needs Docker; runs with {@code mvn -Pkeycloak verify}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.DEFINED_PORT)
class KeycloakLogoutIT {

    private static final int PORT = freePort();
    private static final String APP = "http://localhost:" + PORT;
    private static final String LOGIN = APP + "/oauth2/authorization/keycloak";

    private static final GenericContainer<?> KEYCLOAK = keycloak();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("keycloak.realm", () -> keycloakUrl() + "/realms/eduplanner");
        registry.add("app.public-base-url", () -> APP);
    }

    @Test
    void theHalfLogoutLetsBobInAsAlice() throws Exception {
        Browser browser = new Browser();
        // The page calls fetch('/api/me') before the login. The login must still end on the page.
        assertThat(browser.get(APP + "/api/me").statusCode()).as("before the login").isEqualTo(401);
        assertThat(browser.login(LOGIN, "alice", "alice").uri().toString())
                .as("the page after the login, not the JSON of /api/me").isEqualTo(APP + "/");
        browser.get(APP + "/api/csrf");
        assertThat(browser.cookiesFor(keycloakUrl())).as("Keycloak's cookies").containsKey("KEYCLOAK_IDENTITY");

        // Logout in the BFF only: the front end ignores X-Logout-Url.
        assertThat(browser.post(APP + "/logout").statusCode()).isEqualTo(204);
        assertThat(browser.get(APP + "/api/me").statusCode()).as("BFF session after the logout").isEqualTo(401);

        // Bob clicks "Anmelden". The browser sends Alice's KEYCLOAK_IDENTITY to Keycloak.
        HttpResponse<String> bob = browser.get(LOGIN);
        assertThat(bob.uri().toString()).as("back at the application without a password").startsWith(APP);
        assertThat(browser.get(APP + "/api/me").body()).as("Bob works as").contains("\"name\":\"alice\"");
    }

    @Test
    void rpInitiatedLogoutEndsTheKeycloakSession() throws Exception {
        Browser browser = new Browser();
        browser.login(LOGIN, "alice", "alice");
        browser.get(APP + "/api/csrf");

        HttpResponse<String> logout = browser.post(APP + "/logout");
        String keycloakLogout = logout.headers().firstValue(KeycloakLogout.HEADER).orElseThrow();
        assertThat(keycloakLogout).contains("id_token_hint=");
        // With id_token_hint, Keycloak ends the session without asking and returns at once.
        assertThat(browser.get(keycloakLogout).uri().toString()).isEqualTo(APP + "/");

        HttpResponse<String> nextLogin = browser.get(LOGIN);
        assertThat(nextLogin.body())
                .as("after the logout, the next login needs the password again")
                .contains("name=\"password\"");
    }

    @Test
    void withoutBffSessionKeycloakAsksAndStillEndsTheSsoSession() throws Exception {
        Browser browser = new Browser();
        browser.login(LOGIN, "alice", "alice");
        browser.get(APP + "/api/csrf");
        // Idle timeout: the BFF session is gone, the cookie XSRF-TOKEN is still there.
        browser.forget(APP, "JSESSIONID");

        HttpResponse<String> logout = browser.post(APP + "/logout");
        assertThat(logout.statusCode()).isEqualTo(204);
        String keycloakLogout = logout.headers().firstValue(KeycloakLogout.HEADER).orElseThrow();
        assertThat(keycloakLogout).contains("client_id=" + KeycloakRegistration.CLIENT_ID)
                .doesNotContain("id_token_hint");

        HttpResponse<String> confirmation = browser.get(keycloakLogout);
        assertThat(confirmation.uri().toString()).as("Keycloak asks first").startsWith(keycloakUrl());
        assertThat(browser.submit(confirmation).uri().toString()).isEqualTo(APP + "/");

        assertThat(browser.get(LOGIN).body())
                .as("after the confirmation, the next login needs the password again")
                .contains("name=\"password\"");
    }

    @Test
    void backChannelLogoutEndsTheBffSessionWhenTheSsoSessionEndsElsewhere() throws Exception {
        Browser browser = new Browser();
        browser.login(LOGIN, "alice", "alice");
        assertThat(browser.get(APP + "/api/me").statusCode()).isEqualTo(200);

        // An admin logs Alice out at Keycloak. Keycloak sends a logout token to the BFF.
        String admin = adminToken();
        String users = admin("GET", "/admin/realms/eduplanner/users?exact=true&username=alice", admin).body();
        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(users);
        assertThat(id.find()).as("alice in the realm").isTrue();
        assertThat(admin("POST", "/admin/realms/eduplanner/users/" + id.group(1) + "/logout", admin).statusCode())
                .isEqualTo(204);

        assertThat(browser.get(APP + "/api/me").statusCode())
                .as("BFF session after the back-channel logout")
                .isEqualTo(401);
    }

    @Test
    void keycloakRejectsUnregisteredReturnAddresses() throws Exception {
        String endSession = keycloakUrl() + "/realms/eduplanner/protocol/openid-connect/logout"
                + "?client_id=" + KeycloakRegistration.CLIENT_ID + "&post_logout_redirect_uri=";
        Browser browser = new Browser();
        for (String target : new String[] {"https://evil.example.com/", APP + "/login/oauth2/code/keycloak"}) {
            HttpResponse<String> response = browser.get(endSession + URLEncoder.encode(target, StandardCharsets.UTF_8));
            assertThat(response.statusCode()).as("post_logout_redirect_uri=%s", target).isEqualTo(400);
        }
    }

    private static GenericContainer<?> keycloak() {
        Testcontainers.exposeHostPorts(PORT);
        String realm;
        try {
            realm = Files.readString(Path.of("keycloak/import/realm-eduplanner.json"))
                    .replace("http://localhost:8091", APP)
                    .replace("http://host.docker.internal:8091", "http://host.testcontainers.internal:" + PORT);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        GenericContainer<?> container = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.2")
                .withCommand("start-dev", "--import-realm")
                .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
                .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
                .withCopyToContainer(Transferable.of(realm), "/opt/keycloak/data/import/realm-eduplanner.json")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/realms/eduplanner").forPort(8080)
                        .withStartupTimeout(Duration.ofMinutes(3)));
        container.start();
        return container;
    }

    private static String keycloakUrl() {
        return "http://localhost:" + KEYCLOAK.getMappedPort(8080);
    }

    private static String adminToken() throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create(keycloakUrl() + "/realms/master/protocol/openid-connect/token"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "grant_type=password&client_id=admin-cli&username=admin&password=admin"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            Matcher token = Pattern.compile("\"access_token\":\"([^\"]+)\"").matcher(response.body());
            if (!token.find()) {
                throw new AssertionError("No admin token: " + response.body());
            }
            return token.group(1);
        }
    }

    private static HttpResponse<String> admin(String method, String path, String token)
            throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(URI.create(keycloakUrl() + path))
                            .header("Authorization", "Bearer " + token)
                            .method(method, HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
