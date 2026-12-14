package ch.rolfsblog.logout;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OidcBackChannelLogoutHandler;
import org.springframework.security.oauth2.client.oidc.session.InMemoryOidcSessionRegistry;
import org.springframework.security.oauth2.client.oidc.session.OidcSessionRegistry;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/**
 * The filter chain of the BFF: login at Keycloak, CSRF protection with a cookie, and a logout
 * which ends both the BFF session and the SSO session at Keycloak.
 */
@Configuration
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientRepository authorizedClients,
            @Value("${logout-demo.max-login-age:5m}") Duration maxLoginAge,
            @Value("${app.public-base-url}") String publicBaseUrl) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/api/csrf", "/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(Customizer.withDefaults())
                // The CSRF token lives in the cookie XSRF-TOKEN and survives the end of the session.
                // Only so does a logout without a session pass the CsrfFilter.
                .csrf(csrf -> csrf.spa())
                // fetch() gets a status; the login stays a top-level navigation.
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                // The front end's fetch('/api/me') before the login must not become the target after
                // the login: the browser would show JSON instead of the page. Login always ends on "/".
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                // Trap 4: this filter answers 401 after the maximum login age, but not for POST /logout.
                .addFilterAfter(new LoginAgeFilter(maxLoginAge), SecurityContextHolderFilter.class)
                .logout(logout -> logout
                        // Runs before the session ends, also for a back-channel logout. Spring Boot's
                        // default keeps the tokens in an in-memory map, not in the session: invalidating
                        // the session alone would leave them behind.
                        .addLogoutHandler((request, response, authentication) -> {
                            if (authentication != null) {
                                authorizedClients.removeAuthorizedClient(
                                        "keycloak", authentication, request, response);
                            }
                        })
                        .logoutSuccessHandler(new KeycloakLogout(registrations, publicBaseUrl))
                        .deleteCookies("JSESSIONID"))
                // Keycloak calls the BFF from server to server when the SSO session ends elsewhere.
                .oidcLogout(oidc -> oidc.backChannel(Customizer.withDefaults()));
        return http.build();
    }

    /**
     * Ends the BFF session after a logout token from Keycloak.
     *
     * <p>The handler calls the application itself with the session cookie. By default, it uses the
     * address at which Keycloak reached the application. For Keycloak in Docker, that is
     * {@code host.docker.internal}, which the computer itself cannot resolve. The handler therefore
     * calls {@code localhost}. With Spring Session, it would also need
     * {@code setSessionCookieName("SESSION")}.
     *
     * @param registry the sessions per OpenID Connect session ({@code sid})
     * @param port the port of this application
     * @return the handler for back-channel logouts
     */
    @Bean
    OidcBackChannelLogoutHandler oidcLogoutHandler(OidcSessionRegistry registry,
            @Value("${server.port:8080}") int port) {
        OidcBackChannelLogoutHandler handler = new OidcBackChannelLogoutHandler(registry);
        handler.setLogoutUri("http://localhost:" + port + "/logout/connect/back-channel/{registrationId}");
        return handler;
    }

    /**
     * Remembers which BFF session belongs to which SSO session ({@code sid}). The registry lives in
     * the memory of this instance. With several instances, it belongs in a shared store, because
     * Keycloak's call can reach another instance than the login.
     *
     * @return the registry, shared by the login and the back-channel logout
     */
    @Bean
    OidcSessionRegistry oidcSessionRegistry() {
        return new InMemoryOidcSessionRegistry();
    }

    /** Removes ended sessions from the {@link OidcSessionRegistry}. */
    @Bean
    HttpSessionEventPublisher sessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }
}
