package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * users.email 의 정렬 규칙(utf8mb4_0900_ai_ci)은 악센트를 무시해 vicţim@… 으로도 victim@… 계정을 찾는다.
 * 예전에는 인증번호를 찾은 계정의 이메일이 아니라 입력한 이메일로 보내서, 비슷한 주소의 메일함을 가진 사람이 남의 비밀번호를 바꿀 수 있었다.
 */
class LookalikeEmailApiTest extends ApiIntegrationTest {
	@Test
	void 악센트만_다른_주소로는_남의_인증번호를_받을_수_없다() throws Exception {
		signup("victim");
		String lookalike = emailOf("victim").replaceFirst("t", "ţ");
		mailbox.clear();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Long.class, lookalike))
			.as("DB 는 두 주소를 같게 본다").isEqualTo(1);

		requestCode("/auth/password-reset/code", lookalike).andExpect(status().isBadRequest());

		Thread.sleep(200);
		assertThat(mailbox.sentTo(lookalike)).isEmpty();
	}

	@Test
	void 인증번호는_입력한_글자가_아니라_가입한_이메일로_보낸다() throws Exception {
		signup("victim");
		String registered = emailOf("victim");
		mailbox.clear();

		requestCode("/auth/password-reset/code", registered.toUpperCase()).andExpect(status().isNoContent());

		assertThat(mailbox.awaitLatestTo(registered).to()).isEqualTo(registered);
		mockMvc.perform(post("/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", registered.toUpperCase(),
					"verificationCode", mailbox.awaitCodeTo(registered),
					"newPassword", "new-password-1", "newPasswordConfirm", "new-password-1"))))
			.andExpect(status().isOk());
	}

	@Test
	void 악센트가_든_주소로는_가입_인증번호도_받을_수_없다() throws Exception {
		requestCode("/auth/signup/code", "vicţim@example.test").andExpect(status().isBadRequest());
	}
}
