package badamoyeo_api.spot;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 장소 목록 검색은 체험 하나 안에서만 찾는다. 서핑 장소 이름을 바다 여행에서 찾으면 0건이라
 * 사용자는 장소가 없다고 생각했다. 검색어가 어느 체험에 몇 곳 있는지 한 번에 알려 준다.
 */
class SpotSearchSummaryApiTest extends ApiIntegrationTest {

	@Test
	void 검색어가_있는_체험과_장소_수를_많은_순으로_알려_준다() throws Exception {
		spot("surfing", "양양 서피비치", "강원");
		spot("surfing", "양양 죽도", "강원");
		spot("fishing", "양양 남애항", "강원");
		spot("seaTravel", "제주 협재", "제주");

		mockMvc.perform(get("/spots/search-summary").param("keyword", "양양"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].experience", contains("surfing", "fishing")))
			.andExpect(jsonPath("$[*].count", contains(2, 1)));
	}

	@Test
	void 지역_이름으로도_찾고_운영하지_않는_장소는_세지_않는다() throws Exception {
		spot("scuba", "문섬", "제주");
		spot("seaTravel", "협재해변", "제주");
		jdbc.update("UPDATE spots SET active = 0 WHERE name = '협재해변'");

		mockMvc.perform(get("/spots/search-summary").param("keyword", "제주"))
			.andExpect(jsonPath("$[*].experience", contains("scuba")));
	}

	@Test
	void 빈_검색어는_거절한다() throws Exception {
		mockMvc.perform(get("/spots/search-summary").param("keyword", "  "))
			.andExpect(status().isBadRequest());
	}

	private void spot(String experience, String name, String region) {
		jdbc.update("INSERT INTO spots (experience, name, region, lat, lng) VALUES (?, ?, ?, 37.0, 128.0)", experience, name, region);
	}
}
