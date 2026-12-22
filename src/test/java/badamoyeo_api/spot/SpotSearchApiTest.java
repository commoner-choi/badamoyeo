package badamoyeo_api.spot;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import badamoyeo_api.support.ApiIntegrationTest;

class SpotSearchApiTest extends ApiIntegrationTest {

	@Test
	void 지역_이름으로도_장소를_찾는다() throws Exception {
		createSpot("인구해변", "강원", 37.969, 128.761);
		createSpot("중문색달해변", "제주", 33.245, 126.410);

		mockMvc.perform(get("/spots").param("experience", "surfing").param("keyword", "강원"))
			.andExpect(jsonPath("$.items[*].spotName", contains("인구해변")))
			.andExpect(jsonPath("$.totalCount").value(1));
	}

	@Test
	void 검색어의_퍼센트와_밑줄은_글자_그대로_찾는다() throws Exception {
		// LIKE 에서 % 와 _ 는 아무 글자나 뜻해, 그대로 넘기면 '%' 나 '_' 하나로 모든 장소가 나왔다.
		createSpot("인구해변", "강원", 37.969, 128.761);
		createSpot("100%해변", "강원", 37.9, 128.7);

		mockMvc.perform(get("/spots").param("experience", "surfing").param("keyword", "%"))
			.andExpect(jsonPath("$.items[*].spotName", contains("100%해변")));
		mockMvc.perform(get("/spots").param("experience", "surfing").param("keyword", "_"))
			.andExpect(jsonPath("$.totalCount").value(0));
		mockMvc.perform(get("/spots/search-summary").param("keyword", "_"))
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void 검색어_앞뒤_공백은_무시한다() throws Exception {
		createSpot("인구해변", "강원", 37.969, 128.761);

		mockMvc.perform(get("/spots").param("experience", "surfing").param("keyword", "  인구 "))
			.andExpect(jsonPath("$.items[*].spotName", contains("인구해변")));
	}

	@Test
	void 가까운순은_실제_거리로_정렬한다() throws Exception {
		// 경도 1도는 위도 1도보다 짧다. 도 단위로만 비교하면 50km 떨어진 북쪽이 45km 떨어진 동쪽보다 앞선다.
		createSpot("동쪽 45km", "경북", 36.0, 127.5);
		createSpot("북쪽 50km", "충남", 36.45, 127.0);

		mockMvc.perform(get("/spots").param("experience", "surfing").param("sort", "nearby")
				.param("userLat", "36.0").param("userLng", "127.0"))
			.andExpect(jsonPath("$.items[*].spotName", contains("동쪽 45km", "북쪽 50km")));
	}

	@ParameterizedTest
	@ValueSource(strings = {"/spots", "/dashboard"})
	void 오후를_고르면_오후_예보로_순위를_매긴다(String path) throws Exception {
		long goodMorning = createSpot("오전만 좋은 곳", "제주", 33.2, 126.4);
		long goodAfternoon = createSpot("오후에 좋은 곳", "강원", 37.9, 128.7);
		long dailyOnly = createSpot("하루 예보만 있는 곳", "부산", 35.1, 129.1);
		forecast(goodMorning, "오전", "매우좋음");
		forecast(goodMorning, "오후", "매우나쁨");
		forecast(goodAfternoon, "오전", "나쁨");
		forecast(goodAfternoon, "오후", "매우좋음");
		forecast(dailyOnly, "일", "보통");

		mockMvc.perform(get(path).param("experience", "surfing").param("timeSlot", "오후"))
			.andExpect(jsonPath("$.items[*].spotName", contains("오후에 좋은 곳", "하루 예보만 있는 곳", "오전만 좋은 곳")));
		mockMvc.perform(get(path).param("experience", "surfing").param("timeSlot", "오전"))
			.andExpect(jsonPath("$.items[*].spotName", contains("오전만 좋은 곳", "하루 예보만 있는 곳", "오후에 좋은 곳")));
	}

	private void forecast(long spotId, String timeSlot, String totalIndex) {
		jdbc.update("""
			INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index)
			VALUES (?, 'surfing', ?, ?, ?)
			""", spotId, LocalDate.now(), timeSlot, totalIndex);
	}

	@Test
	void 낚시는_화면에_보이는_가장_좋은_어종의_지수로_순위를_매긴다() throws Exception {
		// 같은 시간대에 어종마다 예보가 있다. 화면은 가장 좋은 어종을 보여 주는데 순위는 이름이 앞선 어종으로 매겨,
		// "매우좋음"으로 보이는 곳이 "보통"인 곳보다 뒤에 있었다.
		LocalDate date = LocalDate.now().plusDays(1);
		fishingSpot("가거도", date, "감성돔", "매우나쁨", "참돔", "매우좋음");
		fishingSpot("거문도", date, "감성돔", "보통", "참돔", "보통");

		mockMvc.perform(get("/spots").param("experience", "fishing").param("targetDate", date.toString()))
			.andExpect(jsonPath("$.items[*].spotName", contains("가거도", "거문도")));
		mockMvc.perform(get("/dashboard/markers").param("experience", "fishing").param("targetDate", date.toString()))
			.andExpect(jsonPath("$[?(@.spotName == '가거도')].totalIndex", contains("매우좋음")));
	}

	private void fishingSpot(String name, LocalDate date, String... fishAndIndex) {
		long spotId = createSpot(name, "전남", 34.1, 125.1);
		jdbc.update("UPDATE spots SET experience = 'fishing' WHERE id = ?", spotId);
		for (int i = 0; i < fishAndIndex.length; i += 2) {
			jdbc.update("""
				INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, variant_key, total_index, metrics, raw_data)
				VALUES (?, 'fishing', ?, '오전', ?, ?, JSON_OBJECT('targetFish', ?), JSON_OBJECT())
				""", spotId, date, fishAndIndex[i], fishAndIndex[i + 1], fishAndIndex[i]);
		}
	}
}
