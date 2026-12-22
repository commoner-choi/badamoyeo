package badamoyeo_api.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import badamoyeo_api.ai.gms.GmsResponsesClient;
import badamoyeo_api.support.ApiIntegrationTest;

/** AI 가 고른 조건으로 실제 DB 를 찾아 답을 만드는 데까지 확인한다. AI 만 가짜다. */
class ChatbotSpotSearchApiTest extends ApiIntegrationTest {
	private static final LocalDate TOMORROW = LocalDate.now().plusDays(1);

	@MockitoBean
	private GmsResponsesClient responsesClient;
	@Autowired
	private ChatbotService chatbotService;

	@Test
	void 오전이_나빠도_오후가_좋은_곳을_추천한다() throws Exception {
		// 전에는 언제나 그날의 첫 줄(오전)만 보고 "추천할 장소가 없습니다"라고 답했다.
		forecast("인구해변", "강원", TOMORROW, "오전", "매우나쁨");
		forecast("인구해변", "강원", TOMORROW, "오후", "매우좋음");

		assertThat(ask(Map.of("experience", "surfing", "targetDate", TOMORROW.toString(), "sort", "best")))
			.contains("추천할 만한 장소입니다.", "인구해변", "오후) - 매우좋음");
	}

	@Test
	void 피할_곳은_가장_나쁜_시간대로_알려_준다() throws Exception {
		forecast("인구해변", "강원", TOMORROW, "오전", "좋음");
		forecast("인구해변", "강원", TOMORROW, "오후", "매우나쁨");

		assertThat(ask(Map.of("experience", "surfing", "targetDate", TOMORROW.toString(), "sort", "worst")))
			.contains("피하는 편이 좋은 장소입니다.", "오후) - 매우나쁨");
	}

	@Test
	void 말한_시간대의_예보로_답하고_하루_예보뿐인_곳도_빠뜨리지_않는다() throws Exception {
		forecast("인구해변", "강원", TOMORROW, "오전", "매우좋음");
		forecast("인구해변", "강원", TOMORROW, "오후", "보통");
		forecast("죽도해변", "강원", TOMORROW, "일", "좋음");

		assertThat(ask(Map.of("experience", "surfing", "targetDate", TOMORROW.toString(), "timeSlot", "오후", "sort", "best")))
			.contains("죽도해변").doesNotContain("오전");
	}

	@Test
	void 날짜를_말하지_않으면_지난_예보가_아니라_다가오는_예보로_답한다() throws Exception {
		forecast("철 지난 해변", "강원", TOMORROW.minusDays(60), "오전", "매우좋음");
		assertThat(ask(Map.of("experience", "surfing", "sort", "best"))).doesNotContain("철 지난 해변");

		forecast("인구해변", "강원", TOMORROW, "오전", "좋음");
		assertThat(ask(Map.of("experience", "surfing", "sort", "best"))).contains("인구해변").doesNotContain("철 지난 해변");
	}

	@Test
	void 제주도라고_물어도_제주의_장소를_찾는다() throws Exception {
		forecast("중문색달해변", "제주", TOMORROW, "오전", "좋음");

		assertThat(ask(Map.of("experience", "surfing", "region", "제주도", "targetDate", TOMORROW.toString(), "sort", "best")))
			.contains("중문색달해변");
	}

	@Test
	void 체험을_말하지_않아도_장소로_찾아_답한다() throws Exception {
		// "해운대 어때?" 처럼 체험이 빠진 질문이다. 전에는 Set.of 에 null 을 물어 예외가 나고 502 로 끝났다.
		forecast("해운대해변", "부산", TOMORROW, "오전", "좋음");

		assertThat(ask(Map.of("experience", "", "keyword", "해운대", "targetDate", TOMORROW.toString(), "sort", "best")))
			.contains("해운대해변(서핑");
		assertThat(ask(Map.of("experience", "", "region", "부산", "targetDate", "", "sort", "best"))).contains("해운대해변(서핑");
		assertThat(ask(Map.of("keyword", "해운대"))).contains("해운대해변(서핑");
	}

	private String ask(Map<String, String> arguments) throws Exception {
		var response = objectMapper.createObjectNode();
		response.putArray("output").addObject().put("type", "function_call").put("name", "searchMarineSpots")
			.put("arguments", objectMapper.writeValueAsString(arguments));
		when(responsesClient.execute(any())).thenReturn(response);
		return chatbotService.complete("서핑 추천해줘").content();
	}

	private void forecast(String spot, String region, LocalDate date, String timeSlot, String totalIndex) {
		if (jdbc.queryForObject("SELECT COUNT(*) FROM spots WHERE name = ?", Integer.class, spot) == 0) {
			createSpot(spot, region, 37.9, 128.7);
		}
		jdbc.update("""
			INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index, metrics, raw_data)
			SELECT id, 'surfing', ?, ?, ?, JSON_OBJECT('waveHeight', 1.0), JSON_OBJECT() FROM spots WHERE name = ?
			""", date, timeSlot, totalIndex, spot);
	}
}
