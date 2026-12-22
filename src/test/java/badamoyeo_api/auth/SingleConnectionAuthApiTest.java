package badamoyeo_api.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 시도 횟수는 따로 커밋해야 해서 새 트랜잭션(REQUIRES_NEW)으로 센다. 바깥 트랜잭션 안에서 세면 요청 하나가 커넥션을 두 개 쥔다.
 * 풀 크기만큼 동시에 로그인하면 모두 두 번째 커넥션을 기다리며 멈췄다. 커넥션이 하나뿐인 풀에서도 끝나야 그 일이 없다.
 */
@TestPropertySource(properties = {
	"spring.datasource.hikari.maximum-pool-size=1",
	"spring.datasource.hikari.connection-timeout=1000"
})
class SingleConnectionAuthApiTest extends ApiIntegrationTest {
	private static final String NEW_PASSWORD = "new-password-1";
	private String email;

	@BeforeEach
	void user() {
		email = emailOf("surfer");
	}

	@Test
	void 가입과_로그인() throws Exception {
		signup("surfer");

		send(post("/auth/login"), null, Map.of("email", email, "password", PASSWORD)).andExpect(status().isOk());
		send(post("/auth/login"), null, Map.of("email", email, "password", "wrong-password")).andExpect(status().isUnauthorized());
	}

	@Test
	void 비밀번호_찾기() throws Exception {
		signup("surfer");
		mailbox.clear();
		requestCode("/auth/password-reset/code", email).andExpect(status().isNoContent());

		send(post("/auth/password-reset"), null, Map.of("email", email, "verificationCode", mailbox.awaitCodeTo(email),
			"newPassword", NEW_PASSWORD, "newPasswordConfirm", NEW_PASSWORD)).andExpect(status().isOk());
	}

	@Test
	void 비밀번호_변경과_탈퇴() throws Exception {
		String authorization = signup("surfer");

		String response = send(patch("/users/me/password"), authorization, Map.of("currentPassword", PASSWORD,
			"newPassword", NEW_PASSWORD, "newPasswordConfirm", NEW_PASSWORD))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		String renewed = "Bearer " + objectMapper.readTree(response).get("accessToken").asText();
		send(delete("/users/me"), renewed, Map.of("password", NEW_PASSWORD)).andExpect(status().is2xxSuccessful());
	}

	private org.springframework.test.web.servlet.ResultActions send(MockHttpServletRequestBuilder request, String authorization,
		Object body) throws Exception {
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
	}
}
