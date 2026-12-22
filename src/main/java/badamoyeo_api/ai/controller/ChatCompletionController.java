package badamoyeo_api.ai.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import badamoyeo_api.ai.config.AiRateLimitConfig;
import badamoyeo_api.ai.dto.ChatCompletionRequest;
import badamoyeo_api.ai.dto.ChatCompletionResponse;
import badamoyeo_api.ai.service.ChatbotService;
import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.common.RequestRateLimiter;
import badamoyeo_api.common.TooManyRequestsException;

@RestController
@RequestMapping("/ai/chat-completions")
public class ChatCompletionController {
	private final ChatbotService chatbotService;
	private final RequestRateLimiter chatRateLimiter;

	public ChatCompletionController(ChatbotService chatbotService,
		@Qualifier("chatRateLimiter") RequestRateLimiter chatRateLimiter) {
		this.chatbotService = chatbotService;
		this.chatRateLimiter = chatRateLimiter;
	}

	@PostMapping
	public ChatCompletionResponse create(
		@AuthenticationPrincipal AuthUser authUser,
		HttpServletRequest httpRequest,
		@Valid @RequestBody ChatCompletionRequest request
	) {
		chatRateLimiter.tryAcquire(AiRateLimitConfig.clientKey(authUser, httpRequest)).ifPresent(retryAfter -> {
			throw new TooManyRequestsException("AI에게 질문을 너무 자주 보냈습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
		});
		return chatbotService.complete(request.message());
	}
}
