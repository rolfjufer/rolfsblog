package ch.rolfsblog.logout;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The API for the front end. No endpoint returns a token. */
@RestController
class ApiController {

    /**
     * What the front end may know about the user.
     *
     * @param name the user name at Keycloak
     * @param email the e-mail address
     */
    record UserInfo(String name, String email) {
    }

    /**
     * Shows who is logged in. Without a session, the answer is {@code 401}.
     *
     * @param user the user from the ID token
     * @return name and e-mail address
     */
    @GetMapping("/api/me")
    UserInfo me(@AuthenticationPrincipal OidcUser user) {
        return new UserInfo(user.getPreferredUsername(), user.getEmail());
    }

    /**
     * Writes the cookie {@code XSRF-TOKEN}. Spring Security creates the CSRF token only when
     * something reads it.
     *
     * @param token the CSRF token of the request
     */
    @GetMapping("/api/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void csrf(CsrfToken token) {
        token.getToken();
    }
}
