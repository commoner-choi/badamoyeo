package badamoyeo_api.ai.analysis.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisRow;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSource;
import badamoyeo_api.ai.analysis.mapper.AiSpotAnalysisMapper;
import badamoyeo_api.ai.analysis.service.AiSpotAnalysisGenerator;
import badamoyeo_api.ai.analysis.service.AiSpotAnalysisService;
import badamoyeo_api.ai.config.AiRateLimitConfig;
import badamoyeo_api.auth.security.JwtAuthenticationFilter;
import badamoyeo_api.common.ApiExceptionHandler;

@WebMvcTest(AiSpotAnalysisController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({ApiExceptionHandler.class, AiRateLimitConfig.class, AiSpotAnalysisService.class})
@TestPropertySource(properties = "app.ai.analysis.limit-per-minute=2")
class AiSpotAnalysisRateLimitTest {
	private static final LocalDateTime UPDATED_AT = LocalDateTime.of(2026, 6, 23, 9, 10);
	private static final long CACHED_SPOT = 99L;

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AiSpotAnalysisMapper mapper;

	@MockitoBean
	private AiSpotAnalysisGenerator generator;

	@MockitoBean
	private JwtAuthenticationFilter jwtAuthenticationFilter;

	@BeforeEach
	void setUp() {
		// 장소마다 예보 id 가 다르고, CACHED_SPOT 만 분석이 저장돼 있다.
		when(mapper.findSource(anyLong(), any(), any(), any())).thenAnswer(call -> source(call.getArgument(0)));
		when(mapper.findAnalysis(CACHED_SPOT * 10)).thenReturn(new AiSpotAnalysisRow(
			CACHED_SPOT, CACHED_SPOT * 10, "surfing", "중문", LocalDate.of(2026, 6, 23), "오전", "좋음",
			true, "파고가 안정적입니다.", UPDATED_AT, UPDATED_AT));
		when(generator.generate(any())).thenReturn(new AiSpotAnalysisContent("파고가 안정적입니다."));
	}

	@Test
	void 로그인_없이_장소를_바꿔_가며_요청해도_한_사람이_1분에_부를_수_있는_AI는_정해져_있다() throws Exception {
		// 분석이 없는 장소를 하나씩 요청하면 그때마다 유료 AI 를 부른다. 챗봇만 막으면 이쪽으로 비용을 쓰게 할 수 있었다.
		analyze(1, "10.0.0.1").andExpect(status().isOk());
		analyze(2, "10.0.0.1").andExpect(status().isOk());
		analyze(3, "10.0.0.1").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
		analyze(3, "10.0.0.2").andExpect(status().isOk());

		verify(generator, times(3)).generate(any());
	}

	@Test
	void 저장된_분석을_읽는_것은_AI를_부르지_않으므로_세지_않는다() throws Exception {
		for (int i = 0; i < 5; i++) {
			analyze(CACHED_SPOT, "10.0.0.3").andExpect(status().isOk());
		}
		analyze(1, "10.0.0.3").andExpect(status().isOk());

		verify(generator, times(1)).generate(any());
	}

	private ResultActions analyze(long spotId, String clientIp) throws Exception {
		return mockMvc.perform(get("/spots/{spotId}/ai-analysis", spotId).with(request -> {
			request.setRemoteAddr(clientIp);
			return request;
		}));
	}

	private static AiSpotAnalysisSource source(long spotId) {
		return new AiSpotAnalysisSource(spotId, spotId * 10, "surfing", "중문", "제주",
			LocalDate.of(2026, 6, 23), "오전", "좋음", "맑음", null, Map.of("waveHeight", 1.2), UPDATED_AT);
	}
}
