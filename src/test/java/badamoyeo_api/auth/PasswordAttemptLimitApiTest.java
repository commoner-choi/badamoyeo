package badamoyeo_api.auth;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.auth.service.PasswordAttemptRecorder;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 비밀번호는 몇 번이든 대입해 볼 수 있었다. 계정마다 연속으로 5번 틀리면 15분 동안 막는다.
 * 로그인, 비밀번호 변경, 탈퇴는 같은 비밀번호를 확인하므로 틀린 횟수를 함께 센다.
 */
class PasswordAttemptLimitApiTest extends ApiIntegrationTest {
	@Autowired
	private PasswordAttemptRecorder recorder;


	@Test
	void 로그인에서_5번_틀리면_맞는_비밀번호도_막는다() throws Exception {
		signup("서퍼");
		for (int i = 0; i < 4; i++) {
			login("wrong-password").andExpect(status().isUnauthorized());
		}

		login("wrong-password")
			.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.message").value(containsString("15분")));
		login(PASSWORD).andExpect(status().isTooManyRequests());
	}

	@Test
	void 잠금_시간이_지나면_다시_로그인할_수_있다() throws Exception {
		signup("서퍼");
		for (int i = 0; i < 5; i++) {
			login("wrong-password");
		}
		jdbc.update("UPDATE users SET password_locked_until = NOW() - INTERVAL 1 SECOND");

		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 맞게_로그인하면_틀린_횟수를_처음부터_센다() throws Exception {
		signup("서퍼");
		for (int i = 0; i < 4; i++) {
			login("wrong-password").andExpect(status().isUnauthorized());
		}
		login(PASSWORD).andExpect(status().isOk());

		for (int i = 0; i < 4; i++) {
			login("wrong-password").andExpect(status().isUnauthorized());
		}
		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 비밀번호_변경에서_틀린_횟수도_로그인과_함께_센다() throws Exception {
		String user = signup("서퍼");
		for (int i = 0; i < 4; i++) {
			changePassword(user, "wrong-password").andExpect(status().isBadRequest());
		}

		changePassword(user, "wrong-password").andExpect(status().isTooManyRequests());
		login(PASSWORD).andExpect(status().isTooManyRequests());
	}

	@Test
	void 탈퇴에서_틀린_비밀번호는_400이고_횟수를_센다() throws Exception {
		String user = signup("서퍼");
		// 401 을 받으면 화면은 토큰이 만료된 줄 알고 토큰을 갱신한 뒤 같은 요청을 다시 보낸다.
		withdraw(user, "wrong-password")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("비밀번호가 일치하지 않습니다."));
		for (int i = 0; i < 3; i++) {
			withdraw(user, "wrong-password");
		}

		withdraw(user, "wrong-password").andExpect(status().isTooManyRequests());
		withdraw(user, PASSWORD).andExpect(status().isTooManyRequests());
	}

	private ResultActions login(String password) throws Exception {
		return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", emailOf("서퍼"), "password", password))));
	}

	private ResultActions changePassword(String authorization, String currentPassword) throws Exception {
		return mockMvc.perform(patch("/users/me/password").header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of(
				"currentPassword", currentPassword, "newPassword", "new-password", "newPasswordConfirm", "new-password"))));
	}

	private ResultActions withdraw(String authorization, String password) throws Exception {
		return mockMvc.perform(delete("/users/me").header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("password", password))));
	}

	@Test
	void 다섯_번째_비교_도중에_서버가_죽어도_잠금은_시간이_지나면_풀린다() throws Exception {
		// 전에는 횟수를 먼저 5로 올리고 풀릴 시각은 비교한 뒤에 따로 적었다. 그 사이에 죽으면 풀릴 시각이 없어,
		// 맞는 비밀번호도 끝없이 "요청이 몰렸습니다"(429)를 받았다.
		signup("서퍼");
		long userId = jdbc.queryForObject("SELECT id FROM users", Long.class);
		for (int i = 0; i < 5; i++) {
			recorder.reserve(userId, 5, 15);
		}

		login(PASSWORD).andExpect(status().isTooManyRequests());
		jdbc.update("UPDATE users SET password_locked_until = password_locked_until - INTERVAL 15 MINUTE");
		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 네_번_틀린_뒤_다섯_번째에_맞히면_잠기지_않는다() throws Exception {
		signup("서퍼");
		for (int i = 0; i < 4; i++) {
			login("wrong-password");
		}

		login(PASSWORD).andExpect(status().isOk());
		login(PASSWORD).andExpect(status().isOk());
	}
}
