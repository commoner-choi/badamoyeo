package badamoyeo_api.user;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.support.ApiIntegrationTest;

/** 카드에 aiReason 을 더하면서 이 목록의 SQL 에는 넣지 않아, 즐겨찾기가 하나라도 있으면 언제나 500 이었다. */
class FavoriteSpotApiTest extends ApiIntegrationTest {

	@Test
	void 즐겨찾기한_장소를_최근에_넣은_것부터_그날_예보와_함께_돌려준다() throws Exception {
		String me = signup("me");
		long first = createSpot("먼저 넣은 곳", "제주", 33.2, 126.4);
		long second = createSpot("나중에 넣은 곳", "강원", 37.9, 128.7);
		createSpot("넣지 않은 곳", "부산", 35.1, 129.1);
		forecast(first, "오전", "좋음");
		forecast(first, "오후", "나쁨");
		postJson("/spots/" + first + "/favorite", me, Map.of());
		postJson("/spots/" + second + "/favorite", me, Map.of());

		favorites(me, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].spotName", contains("나중에 넣은 곳", "먼저 넣은 곳")))
			.andExpect(jsonPath("$.items[*].favorite", contains(true, true)))
			.andExpect(jsonPath("$.items[0].forecasts", hasSize(0)))
			.andExpect(jsonPath("$.items[1].forecasts[*].timeSlot", contains("오전", "오후")))
			.andExpect(jsonPath("$.totalCount").value(2));
	}

	@Test
	void 시간대를_고르면_그_시간대_예보가_있는_장소만_돌려준다() throws Exception {
		String me = signup("me");
		long morningOnly = createSpot("오전만 있는 곳", "제주", 33.2, 126.4);
		long afternoon = createSpot("오후도 있는 곳", "강원", 37.9, 128.7);
		forecast(morningOnly, "오전", "좋음");
		forecast(afternoon, "오전", "좋음");
		forecast(afternoon, "오후", "보통");
		postJson("/spots/" + morningOnly + "/favorite", me, Map.of());
		postJson("/spots/" + afternoon + "/favorite", me, Map.of());

		favorites(me, "오후")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].spotName", contains("오후도 있는 곳")))
			.andExpect(jsonPath("$.items[0].forecasts[*].timeSlot", contains("오후")))
			.andExpect(jsonPath("$.totalCount").value(1));
	}

	@Test
	void 남의_즐겨찾기와_해제한_장소는_나오지_않는다() throws Exception {
		String me = signup("me");
		String other = signup("other");
		long spot = createSpot("인구해변", "강원", 37.969, 128.761);
		postJson("/spots/" + spot + "/favorite", me, Map.of());

		favorites(other, null).andExpect(jsonPath("$.totalCount").value(0));
		mockMvc.perform(delete("/spots/" + spot + "/favorite").header("Authorization", me)).andExpect(status().isNoContent());

		favorites(me, null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
	}

	private ResultActions favorites(String authorization, String timeSlot) throws Exception {
		var request = get("/users/me/favorite-spots").header("Authorization", authorization);
		return mockMvc.perform(timeSlot == null ? request : request.param("timeSlot", timeSlot));
	}

	private void forecast(long spotId, String timeSlot, String totalIndex) {
		jdbc.update("INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index, metrics) "
			+ "VALUES (?, 'surfing', ?, ?, ?, '{}')", spotId, LocalDate.now(), timeSlot, totalIndex);
	}
}
