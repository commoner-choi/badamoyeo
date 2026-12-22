package badamoyeo_api.ingestion.service;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.recommendation.service.AiRecommendationService;
import badamoyeo_api.ingestion.dto.IngestionResult;

/**
 * 예보 수집과 그에 이어지는 AI 추천 갱신을 한 묶음으로, 한 번에 하나만 돌린다.
 *
 * <p>정해진 시각의 수집과 관리자가 직접 부른 수집이 같은 자물쇠를 쓴다. 겹치면 공공 API 하루 호출량과
 * AI 사용료를 두 번 쓴다. 자물쇠는 이 서버의 메모리에 있어, 서버를 여러 대 띄우면 서버마다 하나씩 돈다.
 */
@Component
public class MarineForecastIngestionJob {
	private static final Logger log = LoggerFactory.getLogger(MarineForecastIngestionJob.class);

	private final MarineForecastIngestionService ingestionService;
	private final AiRecommendationService recommendationService;
	private final AtomicBoolean running = new AtomicBoolean(false);

	public MarineForecastIngestionJob(
		MarineForecastIngestionService ingestionService,
		AiRecommendationService recommendationService
	) {
		this.ingestionService = ingestionService;
		this.recommendationService = recommendationService;
	}

	/** 수집하고 추천까지 갱신한 뒤 돌아온다. 이미 돌고 있으면 아무것도 하지 않고 false 를 준다. */
	public boolean run(LocalDate targetDate) {
		if (!running.compareAndSet(false, true)) {
			return false;
		}
		try {
			refreshRecommendations(ingestionService.ingestAll(targetDate));
			return true;
		} finally {
			running.set(false);
		}
	}

	/**
	 * 관리자 요청. 수집 결과는 바로 돌려주고, 날짜마다 AI 를 부르느라 오래 걸리는 추천 갱신은 뒤에서 이어 한다.
	 * 자물쇠는 추천 갱신까지 끝나야 풀린다.
	 */
	public List<IngestionResult> ingestThenRefresh(LocalDate targetDate) {
		if (!running.compareAndSet(false, true)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 예보를 수집하고 있습니다. 끝난 뒤 다시 시도해 주세요.");
		}
		boolean refreshing = false;
		try {
			List<IngestionResult> results = ingestionService.ingestAll(targetDate);
			Thread.ofPlatform().name("recommendation-refresh").daemon(true).start(() -> {
				try {
					refreshRecommendations(results);
				} finally {
					running.set(false);
				}
			});
			refreshing = true;
			return results;
		} finally {
			if (!refreshing) {
				running.set(false);
			}
		}
	}

	/** 추천은 언제나 오늘부터의 날짜만 만든다. 지난 날짜를 다시 수집해도 그 날짜에 AI 사용료를 쓰지 않는다. */
	private void refreshRecommendations(List<IngestionResult> results) {
		LocalDate today = LocalDate.now();
		for (IngestionResult result : results) {
			if (result.savedCount() <= 0) {
				continue;
			}
			try {
				recommendationService.refreshIfChanged(result.experience(), today);
				log.info("Refreshed AI spot recommendations for all forecast dates. experience={}, baseDate={}",
					result.experience(), today);
			} catch (Exception exception) {
				log.error("Failed to refresh AI spot recommendations. experience={}, baseDate={}",
					result.experience(), today, exception);
			}
		}
	}
}
