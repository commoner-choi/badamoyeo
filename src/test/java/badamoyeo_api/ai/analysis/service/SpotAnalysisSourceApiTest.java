package badamoyeo_api.ai.analysis.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import badamoyeo_api.support.ApiIntegrationTest;

/** 어떤 예보를 분석하는지, 추천 여부를 누가 정하는지 확인한다. */
class SpotAnalysisSourceApiTest extends ApiIntegrationTest {
	private static final LocalDate TOMORROW = LocalDate.now().plusDays(1);

	@MockitoBean
	private AiSpotAnalysisGenerator generator;
	private long spotId;

	@BeforeEach
	void spot() {
		spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		when(generator.generate(any())).thenReturn(new AiSpotAnalysisContent("파고가 높습니다."));
	}

	@Test
	void 고른_시간대를_분석하고_추천_여부는_종합지수로_정한다() throws Exception {
		forecast(TOMORROW, "오전", "매우나쁨");
		forecast(TOMORROW, "오후", "좋음");

		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId).param("targetDate", TOMORROW.toString()).param("timeSlot", "오후"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.timeSlot").value("오후"))
			.andExpect(jsonPath("$.recommended").value(true));
		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId).param("targetDate", TOMORROW.toString()).param("timeSlot", "오전"))
			.andExpect(jsonPath("$.recommended").value(false));
		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId).param("timeSlot", "저녁"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void 날짜를_고르지_않으면_지난_예보는_분석하지_않는다() throws Exception {
		forecast(TOMORROW.minusDays(40), "오전", "좋음");
		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId)).andExpect(status().isNotFound());

		forecast(TOMORROW, "오전", "좋음");
		mockMvc.perform(get("/spots/{id}/ai-analysis", spotId))
			.andExpect(jsonPath("$.forecastDate").value(TOMORROW.toString()));
	}

	private void forecast(LocalDate date, String timeSlot, String totalIndex) {
		jdbc.update("""
			INSERT INTO marine_forecasts (spot_id, experience, forecast_date, time_slot, total_index, metrics, raw_data)
			VALUES (?, 'surfing', ?, ?, ?, JSON_OBJECT('waveHeight', 1.0), JSON_OBJECT())
			""", spotId, date, timeSlot, totalIndex);
	}
}
