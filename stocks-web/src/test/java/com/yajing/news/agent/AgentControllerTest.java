package com.yajing.news.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AgentControllerTest {

    @Mock
    private AgentService agentService;

    @Test
    void fourthQuestionReturnsExactLimitMessageWithoutCallingAgent() {
        AgentController controller = new AgentController(agentService);
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(agentService.answer(anyString()))
                .thenReturn(new AgentService.Answer("answer", List.of(), "test-model"));

        for (int i = 0; i < AgentController.MAX_QUESTIONS; i++) {
            ResponseEntity<?> response = controller.chat(new AgentChatRequest("question " + i), request);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            AgentChatResponse body = (AgentChatResponse) response.getBody();
            assertThat(body.answer()).isEqualTo("answer");
            assertThat(body.remaining()).isEqualTo(AgentController.MAX_QUESTIONS - i - 1);
            assertThat(body.limitReached()).isFalse();
        }

        ResponseEntity<?> fourth = controller.chat(new AgentChatRequest("question 3"), request);
        assertThat(fourth.getStatusCode()).isEqualTo(HttpStatus.OK);
        AgentChatResponse body = (AgentChatResponse) fourth.getBody();
        assertThat(body.answer()).isEqualTo(AgentController.LIMIT_MESSAGE);
        assertThat(body.limitReached()).isTrue();
        assertThat(body.remaining()).isZero();
        assertThat(body.sources()).isEmpty();
        verify(agentService, times(AgentController.MAX_QUESTIONS)).answer(anyString());
    }

    @Test
    void blankQuestionDoesNotConsumeQuota() {
        AgentController controller = new AgentController(agentService);
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<?> response = controller.chat(new AgentChatRequest("   "), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(agentService);
    }
}
