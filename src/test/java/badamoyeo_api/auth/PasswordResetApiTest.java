package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * 비밀번호를 잊으면 계정을 되찾을 방법이 없었다. 이메일로 받은 인증번호와 새 비밀번호를 보내면 바꾸고 바로 로그인된다.
 * 가입했는지는 응답으로 드러내지 않는다. 바꾸면 다른 기기의 로그인은 풀린다(비밀번호를 훔친 사람을 내보낸다).
 */
class PasswordResetApiTest extends ApiIntegrationTest {
	private static final String NEW_PASSWORD = "new-password-1";

	@Test
	void 인증번호로_비밀번호를_바꾸고_바로_로그인된다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		requestCode("/auth/password-reset/code", email).andExpect(status().isNoContent());

		reset(email, mailbox.awaitCodeTo(email), NEW_PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isNotEmpty())
			.andExpect(cookie().httpOnly("refreshToken", true));

		login(email, NEW_PASSWORD).andExpect(status().isOk());
		login(email, PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void 바꾸면_다른_기기의_로그인이_풀린다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		Cookie otherDevice = login(email, PASSWORD).andReturn().getResponse().getCookie("refreshToken");
		requestCode("/auth/password-reset/code", email);

		reset(email, mailbox.awaitCodeTo(email), NEW_PASSWORD).andExpect(status().isOk());

		mockMvc.perform(post("/auth/refresh").cookie(otherDevice)).andExpect(status().isUnauthorized());
	}

	@Test
	void 비밀번호를_틀려_잠긴_계정도_풀린다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		for (int i = 0; i < 5; i++) {
			login(email, "wrong-password");
		}
		login(email, PASSWORD).andExpect(status().isTooManyRequests());
		requestCode("/auth/password-reset/code", email);

		reset(email, mailbox.awaitCodeTo(email), NEW_PASSWORD).andExpect(status().isOk());

		login(email, NEW_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 가입하지_않은_이메일도_같은_응답이고_메일은_보내지_않는다() throws Exception {
		String email = emailOf("없는사람");

		requestCode("/auth/password-reset/code", email).andExpect(status().isNoContent());

		Thread.sleep(200);
		assertThat(mailbox.sentTo(email)).isEmpty();
		reset(email, "123456", NEW_PASSWORD)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("인증번호가 올바르지 않거나 만료되었습니다. 인증번호를 다시 받아 주세요."));
	}

	@Test
	void 소셜_계정에는_인증번호_대신_소셜_로그인_안내를_보낸다() throws Exception {
		String email = emailOf("구글");
		jdbc.update("INSERT INTO users (email, nickname, provider, provider_id) VALUES (?, '구글', 'GOOGLE', 'g-1')", email);

		requestCode("/auth/password-reset/code", email).andExpect(status().isNoContent());

		String body = mailbox.awaitLatestTo(email).body();
		assertThat(body).contains("Google").doesNotContainPattern("\\b\\d{6}\\b");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM email_verification_codes", Long.class)).isZero();
	}

	@Test
	void 가입_인증번호로는_비밀번호를_바꿀_수_없다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		storeCode("SIGNUP", email, "123456");

		reset(email, "123456", NEW_PASSWORD).andExpect(status().isBadRequest());
		login(email, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 새_비밀번호와_확인이_다르면_바꾸지_않고_인증번호도_그대로_쓸_수_있다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		requestCode("/auth/password-reset/code", email);
		String code = mailbox.awaitCodeTo(email);

		mockMvc.perform(post("/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", email, "verificationCode", code,
					"newPassword", NEW_PASSWORD, "newPasswordConfirm", "different-password"))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("새 비밀번호가 서로 다릅니다."));

		reset(email, code, NEW_PASSWORD).andExpect(status().isOk());
	}

	private ResultActions reset(String email, String code, String newPassword) throws Exception {
		return mockMvc.perform(post("/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", email, "verificationCode", code,
				"newPassword", newPassword, "newPasswordConfirm", newPassword))));
	}

	private ResultActions login(String email, String password) throws Exception {
		return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))));
	}
}
