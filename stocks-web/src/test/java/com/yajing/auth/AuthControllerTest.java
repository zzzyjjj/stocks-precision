package com.yajing.auth;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuthControllerTest {

    private AuthController controller() {
        SiteAuthProperties properties = new SiteAuthProperties();
        properties.setUsername("admin");
        properties.setPassword("secret");
        return new AuthController(new AuthService(properties));
    }

    @Test
    void loginCreatesAuthenticatedSessionAndLogoutInvalidatesIt() {
        AuthController controller = controller();
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Map<String, Object>> response = controller.login(
                new AuthController.LoginRequest("admin", "secret"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("authenticated", true);
        MockHttpSession session = (MockHttpSession) request.getSession(false);
        assertThat(session).isNotNull();
        assertThat(session.getAttribute(AuthService.SESSION_USER)).isEqualTo("admin");
        assertThat(controller.me(request)).containsEntry("authenticated", true);

        controller.logout(request);

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void wrongPasswordDoesNotCreateSession() {
        AuthController controller = controller();
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Map<String, Object>> response = controller.login(
                new AuthController.LoginRequest("admin", "wrong"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(request.getSession(false)).isNull();
    }

    @Test
    void unconfiguredLoginReturnsServiceUnavailable() {
        SiteAuthProperties properties = new SiteAuthProperties();
        properties.setUsername("admin");
        properties.setPassword("");
        AuthController controller = new AuthController(new AuthService(properties));
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Map<String, Object>> response = controller.login(
                new AuthController.LoginRequest("admin", "secret"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
