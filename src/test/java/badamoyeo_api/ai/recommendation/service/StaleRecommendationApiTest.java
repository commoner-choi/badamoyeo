package badamoyeo_api.ai.recommendation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.recommendation.dto.AiRecommendationCandidate;
import badamoyeo_api.ai.recommendation.dto.AiRecommendationItem;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 예보는 하루 네 번 다시 받는데 AI 추천은 날짜마다 처음 한 번만 만들었다. 그래서 예보가 "매우나쁨"으로 바뀐 장소가
 * "파도가 잔잔하다"는 이유와 함께 1위로 남았다. AI 사용료를 아끼려는 원래 의도는 지키면서,
 * 추천의 근거인 종합 지수가 바뀐 날짜만 다시 만든다.
 */
class StaleRecommendationApiTest extends ApiIntegrationTest {
	private static final LocalDate DATE = LocalDate.of(2026, 12, 21);

	@MockitoBean
	private AiRecommendationGenerator generator;
	@Autowired
	private AiRecommendationService recommendationService;

	@BeforeEach
	void sixSurfingSpotsWithForecasts() {
		for (int i = 1; i <= 6; i++) {
			long spotId = createSpot("해변" + i, "강원", 37.9 + i * 0.01, 128.7);
			jdbc.update("""
				INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index, metrics, raw_data)
				VALUES (?, 'surfing', ?, '오전', '좋음', JSON_OBJECT('waveHeight', 1.0), JSON_OBJECT())
				""", spotId, DATE);
		}
		when(generator.generate(eq("surfing"), any())).thenAnswer(invocation -> {
			List<AiRecommendationCandidate> candidates = invocation.getArgument(1);
			return IntStream.range(0, Math.min(6, candidates.size()))
				.mapToObj(i -> new AiRecommendationItem(candidates.get(i).spotId(), i + 1, "이유 " + (i + 1)))
				.toList();
		});
	}

	@Test
	void 예보의_종합_지수가_그대로면_AI를_다시_부르지_않는다() {
		recommendationService.refreshIfChanged("surfing", DATE);
		// 수집이 다시 돌아 파고 같은 수치만 조금 바뀌었다.
		jdbc.update("UPDATE marine_forecasts SET metrics = JSON_OBJECT('waveHeight', 1.1)");

		recommendationService.refreshIfChanged("surfing", DATE);

		verify(generator, times(1)).generate(eq("surfing"), any());
	}

	@Test
	void 예보의_종합_지수가_바뀌면_그_날짜의_추천을_다시_만든다() {
		recommendationService.refreshIfChanged("surfing", DATE);
		jdbc.update("UPDATE marine_forecasts SET total_index = '매우나쁨' WHERE spot_id = "
			+ "(SELECT id FROM spots WHERE name = '해변1')");

		recommendationService.refreshIfChanged("surfing", DATE);

		verify(generator, times(2)).generate(eq("surfing"), any());
		assertThat(recommendedSpots()).hasSize(5).doesNotContain("해변1");
	}

	@Test
	void 갈_만한_곳이_하나도_없는_날은_추천을_비운다() {
		recommendationService.refreshIfChanged("surfing", DATE);
		jdbc.update("UPDATE marine_forecasts SET total_index = '나쁨'");

		recommendationService.refreshIfChanged("surfing", DATE);

		// 여섯 곳을 채우려고 나쁜 곳을 추천하지 않는다. 어제 만든 추천도 남기지 않는다.
		assertThat(recommendedSpots()).isEmpty();
		verify(generator, times(1)).generate(eq("surfing"), any());
	}

	private List<String> recommendedSpots() {
		return jdbc.queryForList("""
			SELECT s.name FROM ai_spot_recommendations r JOIN spots s ON s.id = r.spot_id
			WHERE r.forecast_date = ? ORDER BY r.rank_no
			""", String.class, DATE);
	}

	@Test
	void AI가_실패해도_하루_종일_나빠진_곳은_추천에서_뺀다() {
		recommendationService.refreshIfChanged("surfing", DATE);
		jdbc.update("UPDATE marine_forecasts SET total_index = '매우나쁨' WHERE spot_id = "
			+ "(SELECT id FROM spots WHERE name = '해변1')");
		doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI down")).when(generator).generate(eq("surfing"), any());

		assertThatThrownBy(() -> recommendationService.refreshIfChanged("surfing", DATE)).hasMessageContaining("AI down");

		assertThat(recommendedSpots()).hasSize(5).doesNotContain("해변1");
	}

	@Test
	void 글_수만_달라져_후보_순서가_바뀌면_AI를_다시_부르지_않는다() {
		recommendationService.refreshIfChanged("surfing", DATE);
		jdbc.update("UPDATE spots SET post_count = 5 WHERE name = '해변6'");

		recommendationService.refreshIfChanged("surfing", DATE);

		verify(generator, times(1)).generate(eq("surfing"), any());
	}
}
