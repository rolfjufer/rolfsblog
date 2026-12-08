package ch.rolfsblog.logout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * A Backend for Frontend (BFF) whose logout also ends the SSO session at Keycloak.
 *
 * <p>The BFF keeps the tokens on the server. The browser only holds the session cookie
 * {@code JSESSIONID} of the BFF and, after the login at Keycloak, Keycloak's own cookie
 * {@code KEYCLOAK_IDENTITY}.
 */
@SpringBootApplication
public class LogoutDemoApplication {

    /**
     * Starts the application on port 8081.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(LogoutDemoApplication.class, args);
    }
}
