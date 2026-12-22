package badamoyeo_api.spot;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import badamoyeo_api.ai.analysis.service.AiSpotAnalysisGenerator;
import badamoyeo_api.support.ApiIntegrationTest;

class SpotDetailApiTest extends ApiIntegrationTest {
	private static final String TODAY = LocalDate.now().toString();

	@MockitoBean
	private AiSpotAnalysisGenerator generator;

	@Test
	void 그날의_시간대별_예보와_만들어_둔_AI_분석을_함께_돌려준다() throws Exception {
		when(generator.generate(any())).thenReturn(new AiSpotAnalysisContent("파도가 낮습니다."));
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		forecast(spotId, "오전", "좋음");
		forecast(spotId, "오후", "나쁨");
		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId).param("targetDate", TODAY).param("timeSlot", "오전"))
			.andExpect(status().isOk());

		mockMvc.perform(get("/spots/{id}", spotId).param("targetDate", TODAY))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.spotName").value("인구해변"))
			.andExpect(jsonPath("$.favorite").value(false))
			.andExpect(jsonPath("$.forecasts[*].timeSlot", contains("오전", "오후")))
			.andExpect(jsonPath("$.forecasts[0].aiAnalysis.recommendationReason").value("파도가 낮습니다."))
			.andExpect(jsonPath("$.forecasts[1].aiAnalysis").isEmpty());
	}

	@Test
	void 예보가_없는_날도_장소는_보여_주고_즐겨찾기_여부를_함께_준다() throws Exception {
		String me = signup("me");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		postJson("/spots/" + spotId + "/favorite", me, Map.of());

		mockMvc.perform(get("/spots/{id}", spotId).header("Authorization", me))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.favorite").value(true))
			.andExpect(jsonPath("$.forecasts", hasSize(0)));
		mockMvc.perform(get("/spots/{id}", spotId + 1)).andExpect(status().isNotFound());
	}

	private void forecast(long spotId, String timeSlot, String totalIndex) {
		jdbc.update("INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index, metrics) "
			+ "VALUES (?, 'surfing', ?, ?, ?, '{}')", spotId, TODAY, timeSlot, totalIndex);
	}
}
