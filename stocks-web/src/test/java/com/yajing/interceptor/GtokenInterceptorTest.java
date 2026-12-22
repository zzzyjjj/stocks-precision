package com.yajing.interceptor;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class GtokenInterceptorTest {

    @Test
    void acceptsMatchingConfiguredToken() throws Exception {
        GtokenInterceptor interceptor = interceptorWithToken("configured-secret");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("gtoken", "configured-secret");

        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();
    }

    @Test
    void rejectsMissingOrWrongToken() throws Exception {
        GtokenInterceptor interceptor = interceptorWithToken("configured-secret");
        MockHttpServletRequest wrong = new MockHttpServletRequest();
        wrong.addHeader("gtoken", "wrong-secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(wrong, response, new Object())).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);

        MockHttpServletRequest missing = new MockHttpServletRequest();
        assertThat(interceptor.preHandle(missing, new MockHttpServletResponse(), new Object())).isFalse();
    }

    @Test
    void rejectsEverythingWhenTokenIsNotConfigured() throws Exception {
        GtokenInterceptor interceptor = interceptorWithToken("");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("gtoken", "any");

        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isFalse();
    }

    private GtokenInterceptor interceptorWithToken(String token) {
        GtokenInterceptor interceptor = new GtokenInterceptor();
        ReflectionTestUtils.setField(interceptor, "expectedToken", token);
        return interceptor;
    }
}
