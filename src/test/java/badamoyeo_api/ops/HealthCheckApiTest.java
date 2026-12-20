package badamoyeo_api.ops;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 배포 환경(Docker, 로드밸런서)이 서버가 살아 있는지, 요청을 받을 준비가 됐는지 물을 주소가 없었다.
 * liveness 는 프로세스만 보고 DB 는 보지 않는다. DB 가 잠깐 끊겼다고 서버를 재시작하면 모두가 함께 재시작을 반복한다.
 * readiness 는 DB 까지 본다. DB 가 끊긴 서버에는 요청을 보내지 않게 한다.
 */
class HealthCheckApiTest extends ApiIntegrationTest {

	@Test
	void 로그인_없이_상태만_알려_주고_내부_정보는_감춘다() throws Exception {
		mockMvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"))
			.andExpect(jsonPath("$.components").doesNotExist());
	}

	@Test
	void 살아_있는지와_준비됐는지를_따로_묻는다() throws Exception {
		mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
		mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void 상태_말고_다른_관리_주소는_열지_않는다() throws Exception {
		mockMvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
		mockMvc.perform(get("/actuator/beans")).andExpect(status().is4xxClientError());
	}
}
