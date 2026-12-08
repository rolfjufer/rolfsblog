package ch.rolfsblog.logout;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Asks for a new login at Keycloak at the latest after a fixed time.
 *
 * <p>After this time, the filter ends the BFF session and answers {@code 401}. The front end then
 * navigates to the login again. The filter measures the age from the issue time of the ID token.
 * This demo never refreshes tokens, so the issue time is the time of the login.
 *
 * <p>The filter lets {@code POST /logout} through (trap 4 in the blog post). The logout ends the
 * session anyway, and it still needs the login: the success handler sends the ID token as
 * {@code id_token_hint} to Keycloak. A {@code 401} here would leave the SSO session at Keycloak
 * alive. The {@code CsrfFilter} runs after this filter and still checks the CSRF token.
 */
final class LoginAgeFilter extends OncePerRequestFilter {

    private static final RequestMatcher LOGOUT =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/logout");

    private final Duration maxLoginAge;

    /**
     * Creates the filter.
     *
     * @param maxLoginAge the time after which a new login is necessary
     */
    LoginAgeFilter(Duration maxLoginAge) {
        this.maxLoginAge = maxLoginAge;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return LOGOUT.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof OidcUser user
                && tooOld(user)) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean tooOld(OidcUser user) {
        Instant login = user.getIdToken().getIssuedAt();
        return login != null && !Instant.now().isBefore(login.plus(maxLoginAge));
    }
}
