package ch.rolfsblog.logout;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trap 4: a filter which rejects old logins must not block the logout. */
@SpringBootTest
@AutoConfigureMockMvc
class LoginAgeFilterTest {

    private static final Duration TOO_OLD = Duration.ofMinutes(6);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ClientRegistrationRepository registrations;

    @Test
    void aFreshLoginReachesTheApi() throws Exception {
        mockMvc.perform(get("/api/me").with(LoggedIn.alice(registrations)))
                .andExpect(status().isOk());
    }

    @Test
    void anOldLoginGets401() throws Exception {
        mockMvc.perform(get("/api/me").with(LoggedIn.aliceLoggedInAgo(registrations, TOO_OLD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anOldLoginCanStillLogOutAtKeycloak() throws Exception {
        String target = mockMvc
                .perform(post("/logout").with(LoggedIn.aliceLoggedInAgo(registrations, TOO_OLD)).with(csrf()))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getHeader(KeycloakLogout.HEADER);

        assertThat(target)
                .as("with a 401 instead, the SSO session at Keycloak would stay alive")
                .contains("id_token_hint=" + LoggedIn.ID_TOKEN);
    }

    @Test
    void theCsrfFilterStillChecksTheLogout() throws Exception {
        mockMvc.perform(post("/logout").with(LoggedIn.aliceLoggedInAgo(registrations, TOO_OLD)))
                .andExpect(status().isForbidden());
    }
}
