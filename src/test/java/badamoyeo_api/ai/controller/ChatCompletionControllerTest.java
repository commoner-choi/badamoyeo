package badamoyeo_api.ai.controller;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.dto.ChatCompletionResponse;
import badamoyeo_api.ai.config.ChatRateLimitConfig;
import badamoyeo_api.ai.service.ChatbotService;
import badamoyeo_api.auth.security.JwtAuthenticationFilter;
import badamoyeo_api.common.ApiExceptionHandler;

@WebMvcTest(ChatCompletionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({ApiExceptionHandler.class, ChatRateLimitConfig.class})
@TestPropertySource(properties = "app.ai.chat.limit-per-minute=2")
class ChatCompletionControllerTest {
	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private ChatbotService chatbotService;

	@MockitoBean
	private JwtAuthenticationFilter jwtAuthenticationFilter;

	@Test
	void createsChatCompletion() throws Exception {
		Instant createdAt = Instant.parse("2026-06-22T03:00:00Z");
		when(chatbotService.complete("서핑 조건을 알려줘"))
			.thenReturn(new ChatCompletionResponse("파고와 풍속을 확인하세요.", createdAt));

		mockMvc.perform(post("/ai/chat-completions")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"message":"서핑 조건을 알려줘"}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content").value("파고와 풍속을 확인하세요."))
			.andExpect(jsonPath("$.createdAt").value("2026-06-22T03:00:00Z"));

		verify(chatbotService).complete("서핑 조건을 알려줘");
	}

	@Test
	void 한_사람이_1분에_보낼_수_있는_질문_수를_넘으면_AI를_부르지_않고_429로_막는다() throws Exception {
		// 질문마다 유료 AI 를 부른다. 막지 않으면 한 사람이 반복해 보내 비용과 AI 사용 한도를 다 쓸 수 있다.
		when(chatbotService.complete("질문")).thenReturn(new ChatCompletionResponse("답", Instant.now()));

		ask("10.0.0.1").andExpect(status().isOk());
		ask("10.0.0.1").andExpect(status().isOk());
		ask("10.0.0.1")
			.andExpect(status().isTooManyRequests())
			.andExpect(header().exists("Retry-After"))
			.andExpect(jsonPath("$.message").value("AI에게 질문을 너무 자주 보냈습니다. 잠시 후 다시 시도해 주세요."));
		ask("10.0.0.2").andExpect(status().isOk());

		verify(chatbotService, times(3)).complete("질문");
	}

	private org.springframework.test.web.servlet.ResultActions ask(String clientIp) throws Exception {
		return mockMvc.perform(post("/ai/chat-completions")
			.with(request -> {
				request.setRemoteAddr(clientIp);
				return request;
			})
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"message\":\"질문\"}"));
	}

	@Test
	void 외부_AI_오류_내용은_사용자에게_보이지_않는다() throws Exception {
		when(chatbotService.complete("서핑 조건을 알려줘")).thenThrow(
			new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GMS request failed: HTTP 401 {internal detail}"));

		mockMvc.perform(post("/ai/chat-completions")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"message":"서핑 조건을 알려줘"}
					"""))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.message").value("일시적인 문제가 생겼습니다. 잠시 후 다시 시도해 주세요."));
	}

	@Test
	void rejectsBlankMessage() throws Exception {
		mockMvc.perform(post("/ai/chat-completions")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"message":" "}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("메시지를 입력해 주세요."));
	}

	@Test
	void rejectsMessageLongerThanLimit() throws Exception {
		String message = "a".repeat(2001);

		mockMvc.perform(post("/ai/chat-completions")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"message\":\"" + message + "\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("메시지는 2000자 이하여야 합니다."));
	}
}
