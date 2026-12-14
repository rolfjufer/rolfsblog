package ch.rolfsblog.logout;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The front end calls {@code fetch('/api/me')} before the login and gets {@code 401}. By default,
 * Spring Security saves this request and redirects to it after the login: the browser would show
 * the JSON of {@code /api/me?continue} instead of the page.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoginLandingTest {

    /** The session attribute of Spring's {@code HttpSessionRequestCache}. */
    private static final String SAVED_REQUEST = "SPRING_SECURITY_SAVED_REQUEST";

    @Autowired
    MockMvc mockMvc;

    @Test
    void aFetchBeforeTheLoginIsNotTheTargetAfterTheLogin() throws Exception {
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());

        assertThat(session.getAttribute(SAVED_REQUEST))
                .as("saved request: after the login, the browser would land on /api/me instead of /")
                .isNull();
    }
}
