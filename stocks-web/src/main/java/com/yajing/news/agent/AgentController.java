package com.yajing.news.agent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 站内问答入口。额度按浏览器 HttpSession 在服务端计数，不信任前端参数。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    static final int MAX_QUESTIONS = 3;
    static final int MAX_QUESTION_LENGTH = 500;
    static final String LIMIT_MESSAGE =
            "由于我的主人是个穷穷哒，她舍不得让你们耗token，因此您只能问3个问题。";
    private static final String SESSION_KEY = "agent.question.count";

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @GetMapping("/usage")
    public Map<String, Object> usage(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return Map.of(
                "limit", MAX_QUESTIONS,
                "remaining", MAX_QUESTIONS - used(session),
                "configured", agentService.isConfigured());
    }

    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestBody AgentChatRequest request, HttpServletRequest httpRequest) {
        String question = request == null ? null : request.question();
        if (!StringUtils.hasText(question)) {
            return ResponseEntity.badRequest().body(Map.of("msg", "请输入问题"));
        }
        question = question.trim();
        if (question.length() > MAX_QUESTION_LENGTH) {
            return ResponseEntity.badRequest().body(Map.of("msg", "问题最多 " + MAX_QUESTION_LENGTH + " 个字符"));
        }

        HttpSession session = httpRequest.getSession(true);
        int used;
        synchronized (session) {
            used = used(session);
            if (used >= MAX_QUESTIONS) {
                return ResponseEntity.ok(new AgentChatResponse(LIMIT_MESSAGE, List.of(), 0, true, null));
            }
            used++;
            session.setAttribute(SESSION_KEY, used);
        }

        AgentService.Answer answer = agentService.answer(question);
        return ResponseEntity.ok(new AgentChatResponse(
                answer.text(),
                answer.sources(),
                MAX_QUESTIONS - used,
                false,
                answer.model()));
    }

    private int used(HttpSession session) {
        if (session == null) {
            return 0;
        }
        Object value = session.getAttribute(SESSION_KEY);
        return value instanceof Integer count ? count : 0;
    }
}
