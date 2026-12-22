package badamoyeo_api.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.recommendation.service.AiRecommendationService;
import badamoyeo_api.ingestion.dto.IngestionResult;
import badamoyeo_api.ingestion.service.MarineForecastIngestionService;
import badamoyeo_api.support.ApiIntegrationTest;

/** 관리자가 직접 부르는 수집. 누가 부를 수 있는지와, 정해진 시각에 도는 수집과 겹치지 않는지 본다. */
class AdminIngestionApiTest extends ApiIntegrationTest {
	@MockitoBean
	private MarineForecastIngestionService ingestionService;
	@MockitoBean
	private AiRecommendationService recommendationService;

	@Test
	void 관리자_권한은_이미_발급된_토큰에도_바로_적용된다() throws Exception {
		String authorization = signup("manager");
		ingest(authorization).andExpect(status().isForbidden());

		setRole("ADMIN");
		ingest(authorization).andExpect(status().isOk());

		// 토큰에 적힌 권한을 믿으면, 권한을 뺏어도 토큰이 만료될 때까지 관리자로 남는다.
		setRole("USER");
		ingest(authorization).andExpect(status().isForbidden());
	}

	@Test
	void 권한이_없으면_이유를_알_수_있는_403을_준다() throws Exception {
		ingest(signup("member"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.message").value("이 기능을 사용할 권한이 없습니다."));
		mockMvc.perform(post("/admin/ingest/marine-forecasts")).andExpect(status().isUnauthorized());
	}

	@Test
	void 수집이_도는_동안_또_부르면_겹쳐_돌리지_않고_409를_준다() throws Exception {
		String authorization = admin();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(ingestionService.ingestAll(any())).thenAnswer(call -> {
			started.countDown();
			release.await(10, TimeUnit.SECONDS);
			return List.of();
		});
		CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> statusOf(authorization));
		assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

		CompletableFuture<Integer> second = CompletableFuture.supplyAsync(() -> statusOf(authorization));
		try {
			assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(409);
		} finally {
			release.countDown();
		}
		assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(200);
	}

	@Test
	void 수집한_예보에_맞춰_AI_추천도_다시_만든다() throws Exception {
		IngestionResult saved = mock(IngestionResult.class);
		when(saved.experience()).thenReturn("surfing");
		when(saved.savedCount()).thenReturn(10);
		when(ingestionService.ingestAll(any())).thenReturn(List.of(saved));

		ingest(admin()).andExpect(status().isOk());

		verify(recommendationService, timeout(3000)).refreshIfChanged("surfing", LocalDate.now());
	}

	@Test
	void 수집이_실패로_끝나도_다음_수집을_막지_않는다() throws Exception {
		String authorization = admin();
		when(ingestionService.ingestAll(any()))
			.thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "openapi.marine.service-key is required"));

		ingest(authorization).andExpect(status().isBadRequest());
		ingest(authorization).andExpect(status().isBadRequest());
	}

	private String admin() throws Exception {
		String authorization = signup("admin");
		setRole("ADMIN");
		return authorization;
	}

	private void setRole(String role) {
		jdbc.update("UPDATE users SET role = ?", role);
	}

	private ResultActions ingest(String authorization) throws Exception {
		return mockMvc.perform(post("/admin/ingest/marine-forecasts").header("Authorization", authorization));
	}

	private int statusOf(String authorization) {
		try {
			return ingest(authorization).andReturn().getResponse().getStatus();
		} catch (Exception exception) {
			throw new IllegalStateException(exception);
		}
	}
}
