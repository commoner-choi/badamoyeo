package badamoyeo_api.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import badamoyeo_api.ai.dto.AiSpotSearchCondition;
import badamoyeo_api.ai.mapper.AiSpotMapper;

class SpotRecommendationToolsTest {
	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
	private static final LocalDate TODAY = LocalDate.of(2026, 6, 23);

	private final AiSpotMapper aiSpotMapper = Mockito.mock(AiSpotMapper.class);
	private final SpotRecommendationTools tools = toolsAt(15);

	@Test
	void normalizesSearchConditionAndLimitsResultSize() {
		tools.searchMarineSpots("surfing", " 제주 ", "", "2026-06-25", "오후", "best", 50);

		assertThat(searched()).isEqualTo(
			new AiSpotSearchCondition("surfing", "제주", null, LocalDate.of(2026, 6, 25), "오후", "best", 10));
	}

	@Test
	void ignoresUnsupportedValuesAndSearchesTheNearestForecastDate() {
		LocalDate nearest = LocalDate.of(2026, 6, 24);
		when(aiSpotMapper.findNearestForecastDate(any(), eq(TODAY))).thenReturn(nearest);

		tools.searchMarineSpots("unknown", "", "", "", "저녁", "unknown", 0);

		assertThat(searched()).isEqualTo(new AiSpotSearchCondition(null, null, null, nearest, null, "best", 1));
	}

	@Test
	void 오늘_이후_예보가_없으면_지난_예보로_대신하지_않는다() {
		assertThat(tools.searchMarineSpots("swimming", "", "", "", "", "best", 2)).isEmpty();

		verify(aiSpotMapper).findNearestForecastDate(List.of("swimming"), TODAY);
		verify(aiSpotMapper, never()).searchSpots(any());
	}

	@Test
	void 오늘을_물으면_지금_시간대를_보고_다른_날은_정하지_않는다() {
		toolsAt(9).searchMarineSpots("surfing", "", "", TODAY.toString(), "", "best", 2);
		tools.searchMarineSpots("surfing", "", "", TODAY.toString(), "", "best", 2);
		tools.searchMarineSpots("surfing", "", "", TODAY.toString(), "오전", "best", 2);
		tools.searchMarineSpots("surfing", "", "", TODAY.plusDays(1).toString(), "", "best", 2);

		ArgumentCaptor<AiSpotSearchCondition> captor = ArgumentCaptor.forClass(AiSpotSearchCondition.class);
		verify(aiSpotMapper, Mockito.times(4)).searchSpots(captor.capture());
		assertThat(captor.getAllValues()).extracting(AiSpotSearchCondition::timeSlot)
			.containsExactly("오전", "오후", "오전", null);
	}

	@ParameterizedTest
	@CsvSource({"제주도,제주", "제주특별자치도,제주", "강원특별자치도,강원", "부산광역시,부산", "전라남도,전남",
		"전북특별자치도,전북", "경상북도,경북", "제주,제주", "신안,신안"})
	void 지역은_저장된_짧은_이름으로_찾는다(String asked, String stored) {
		tools.searchMarineSpots("surfing", asked, "", "2026-06-25", "", "best", 2);

		assertThat(searched().region()).isEqualTo(stored);
	}

	private AiSpotSearchCondition searched() {
		ArgumentCaptor<AiSpotSearchCondition> captor = ArgumentCaptor.forClass(AiSpotSearchCondition.class);
		verify(aiSpotMapper).searchSpots(captor.capture());
		return captor.getValue();
	}

	private SpotRecommendationTools toolsAt(int hour) {
		return new SpotRecommendationTools(aiSpotMapper,
			Clock.fixed(ZonedDateTime.of(TODAY.atTime(hour, 0), SEOUL).toInstant(), SEOUL));
	}
}
