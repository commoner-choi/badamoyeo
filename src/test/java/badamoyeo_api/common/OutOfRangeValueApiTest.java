package badamoyeo_api.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import badamoyeo_api.support.ApiIntegrationTest;

/** 자바는 읽지만 MySQL 에는 넣을 수 없는 값이다. SQL 까지 내려가 500 이 났고, 로그에는 서버 오류로 쌓였다. */
class OutOfRangeValueApiTest extends ApiIntegrationTest {

	@ParameterizedTest
	@CsvSource({"NaN,128", "37,NaN", "Infinity,128", "1e308,1e308", "90.1,128", "37,-180.1"})
	void 있을_수_없는_위치는_400_이다(String lat, String lng) throws Exception {
		mockMvc.perform(get("/spots?experience=surfing&sort=nearby&userLat={lat}&userLng={lng}", lat, lng))
			.andExpect(status().isBadRequest());
		mockMvc.perform(get("/dashboard?experience=surfing&sort=nearby&userLat={lat}&userLng={lng}", lat, lng))
			.andExpect(status().isBadRequest());
	}

	@ParameterizedTest
	@ValueSource(strings = {"+999999999-12-31", "-0001-01-01", "0999-12-31"})
	void DB_에_담을_수_없는_날짜는_400_이다(String date) throws Exception {
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);

		mockMvc.perform(get("/spots?experience=surfing&targetDate={date}", date)).andExpect(status().isBadRequest());
		mockMvc.perform(get("/spots/{id}?targetDate={date}", spotId, date)).andExpect(status().isBadRequest());
		mockMvc.perform(get("/dashboard/markers?experience=surfing&targetDate={date}", date)).andExpect(status().isBadRequest());
	}

	@Test
	void DB_에_담을_수_없는_시각을_적은_목록_위치는_400_이다() throws Exception {
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		String cursor = Base64.getUrlEncoder().withoutPadding()
			.encodeToString("+999999999-12-31T00:00|1".getBytes(StandardCharsets.UTF_8));

		mockMvc.perform(get("/spots/{id}/posts?cursor={cursor}", spotId, cursor)).andExpect(status().isBadRequest());
	}
}
