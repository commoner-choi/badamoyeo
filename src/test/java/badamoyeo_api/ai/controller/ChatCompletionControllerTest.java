package badamoyeo_api.ai.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.dto.ChatCompletionResponse;
import badamoyeo_api.ai.service.ChatbotService;
import badamoyeo_api.auth.security.JwtAuthenticationFilter;
import badamoyeo_api.common.ApiExceptionHandler;

@WebMvcTest(ChatCompletionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiExceptionHandler.class)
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
