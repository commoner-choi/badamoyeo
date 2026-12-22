package badamoyeo_api.ingestion.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import badamoyeo_api.ai.recommendation.service.AiRecommendationService;
import badamoyeo_api.ingestion.service.MarineForecastIngestionJob;
import badamoyeo_api.ingestion.service.MarineForecastIngestionService;

class StartupIngestionTest {
	private final MarineForecastIngestionService ingestionService = mock(MarineForecastIngestionService.class);
	private final AiRecommendationService recommendationService = mock(AiRecommendationService.class);

	@Test
	void 공공_API가_답하지_않아도_서버_시작을_붙잡지_않는다() throws Exception {
		// ApplicationReadyEvent 를 듣는 메서드가 끝나야 스프링이 "요청을 받을 준비가 됐다"고 알린다.
		// 여기서 수집을 기다리면 공공 API 가 느린 동안 readiness 가 503 이라 멀쩡한 서버에 요청이 오지 않는다.
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(ingestionService.ingestAll(any())).thenAnswer(call -> {
			started.countDown();
			release.await(10, TimeUnit.SECONDS);
			return List.of();
		});
		MarineForecastIngestionScheduler scheduler = scheduler(true);

		try {
			assertTimeoutPreemptively(Duration.ofSeconds(3), scheduler::ingestOnStartup);
			assertThat(started.await(3, TimeUnit.SECONDS)).as("수집은 뒤에서 시작돼야 한다").isTrue();
		} finally {
			release.countDown();
		}
	}

	@Test
	void 시작할_때_수집하지_않도록_끄면_부르지_않는다() {
		scheduler(false).ingestOnStartup();

		verifyNoInteractions(ingestionService);
	}

	private MarineForecastIngestionScheduler scheduler(boolean runOnStartup) {
		return new MarineForecastIngestionScheduler(
			new MarineForecastIngestionJob(ingestionService, recommendationService), true, runOnStartup);
	}
}
