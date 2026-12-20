package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.auth.mapper.EmailCodeMapper;
import badamoyeo_api.auth.service.EmailCodeSweeper;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 전에는 이메일 확인 없이 가입해, 남의 이메일로 먼저 가입하면 진짜 주인은 가입도 소셜 로그인도 할 수 없었다(409).
 * 가입 화면에서 이메일로 받은 6자리 인증번호를 함께 보내야 가입된다. 받은 메일함을 가진 사람만 가입할 수 있다.
 */
class EmailSignupApiTest extends ApiIntegrationTest {
	private static final String WRONG = "인증번호가 올바르지 않거나 만료되었습니다. 인증번호를 다시 받아 주세요.";

	@Autowired
	private EmailCodeSweeper sweeper;

	@Autowired
	private EmailCodeMapper emailCodeMapper;

	@Test
	void 메일로_받은_인증번호로_가입한다() throws Exception {
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email).andExpect(status().isNoContent());

		signupWith(email, mailbox.awaitCodeTo(email))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isNotEmpty());
	}

	@Test
	void 인증번호_없이는_가입할_수_없다() throws Exception {
		signupWith(emailOf("서퍼"), null)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("이메일 인증번호를 입력해 주세요."));

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isZero();
	}

	@Test
	void 인증번호는_원문이_아니라_해시로_저장한다() throws Exception {
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email);
		String code = mailbox.awaitCodeTo(email);

		assertThat(jdbc.queryForList("SELECT code_hash FROM email_verification_codes", String.class))
			.hasSize(1)
			.allSatisfy(hash -> assertThat(hash).hasSize(64).doesNotContain(code));
	}

	@Test
	void 다섯_번_틀리면_맞는_번호도_받지_않고_다시_받아야_한다() throws Exception {
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email);
		String code = mailbox.awaitCodeTo(email);
		String wrong = code.equals("000000") ? "111111" : "000000";

		for (int i = 1; i <= 3; i++) {
			signupWith(email, wrong).andExpect(status().isBadRequest());
		}
		signupWith(email, wrong).andExpect(jsonPath("$.message").value("인증번호가 올바르지 않습니다. 1번 더 틀리면 인증번호를 다시 받아야 합니다."));
		signupWith(email, wrong).andExpect(jsonPath("$.message").value("인증번호를 5번 틀렸습니다. 인증번호를 다시 받아 주세요."));

		signupWith(email, code).andExpect(status().isBadRequest());
	}

	@Test
	void 만료된_인증번호는_쓸_수_없다() throws Exception {
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email);
		String code = mailbox.awaitCodeTo(email);
		jdbc.update("UPDATE email_verification_codes SET expires_at = ?", LocalDateTime.now().minusSeconds(1));

		signupWith(email, code).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(WRONG));
	}

	@Test
	void 새로_받으면_예전_인증번호는_쓸_수_없다() throws Exception {
		String email = emailOf("서퍼");
		storeCode("SIGNUP", email, "123456");

		requestCode("/auth/signup/code", email).andExpect(status().isNoContent());

		signupWith(email, "123456").andExpect(status().isBadRequest());
		signupWith(email, mailbox.awaitCodeTo(email)).andExpect(status().isOk());
	}

	@Test
	void 이미_가입한_이메일이면_인증번호를_보내지_않는다() throws Exception {
		signup("서퍼");
		mailbox.clear();

		requestCode("/auth/signup/code", emailOf("서퍼"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
		Thread.sleep(200);
		assertThat(mailbox.sentTo(emailOf("서퍼"))).isEmpty();
	}

	@Test
	void 일_분_안에_다시_받으려_하면_언제_되는지_알려_준다() throws Exception {
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email).andExpect(status().isNoContent());

		requestCode("/auth/signup/code", email)
			.andExpect(status().isTooManyRequests())
			.andExpect(header().exists("Retry-After"))
			.andExpect(jsonPath("$.message").value("인증번호는 1분에 한 번 받을 수 있습니다. 잠시 후 다시 시도해 주세요."));
	}

	@Test
	void 다른_주소에서_뜬_화면도_언제_다시_받을_수_있는지_읽을_수_있다() throws Exception {
		// 화면(5173)과 서버(8080)는 주소가 달라, 서버가 알려 주지 않으면 브라우저가 Retry-After 를 화면에 숨긴다.
		String email = emailOf("서퍼");
		requestCode("/auth/signup/code", email);

		mockMvc.perform(post("/auth/signup/code").header("Origin", "http://localhost:5173")
				.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("email", email))))
			.andExpect(status().isTooManyRequests())
			.andExpect(header().string("Access-Control-Expose-Headers", containsString("Retry-After")));
	}

	@Test
	void 올바르지_않은_이메일이면_보내지_않는다() throws Exception {
		requestCode("/auth/signup/code", "not-an-email")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("올바른 이메일을 입력해 주세요."));
	}

	@Test
	void 인증번호를_쓴_것으로_표시하는_건_한_번만_된다() {
		// 두 요청이 둘 다 맞는 번호로 확인을 통과해도, 쓴 것으로 표시하는 UPDATE 는 먼저 온 하나만 1을 받는다.
		insertCode("a@example.test", LocalDateTime.now().plusMinutes(5), null);
		Long id = jdbc.queryForObject("SELECT id FROM email_verification_codes", Long.class);

		assertThat(emailCodeMapper.consume(id, LocalDateTime.now())).isOne();
		assertThat(emailCodeMapper.consume(id, LocalDateTime.now())).isZero();
	}

	@Test
	void 쓰였거나_만료된_인증번호는_매일_지운다() throws Exception {
		LocalDateTime now = LocalDateTime.now();
		insertCode("expired@example.test", now.minusMinutes(1), null);
		insertCode("used@example.test", now.plusMinutes(5), now.minusMinutes(1));
		insertCode("alive@example.test", now.plusMinutes(5), null);

		sweeper.sweep();

		assertThat(jdbc.queryForList("SELECT email FROM email_verification_codes", String.class)).containsExactly("alive@example.test");
	}

	private void insertCode(String email, LocalDateTime expiresAt, LocalDateTime usedAt) {
		jdbc.update("INSERT INTO email_verification_codes (email, purpose, code_hash, expires_at, used_at, created_at) "
			+ "VALUES (?, 'SIGNUP', SHA2(?, 256), ?, ?, ?)", email, email, expiresAt, usedAt, LocalDateTime.now());
	}

	private ResultActions signupWith(String email, String code) throws Exception {
		Map<String, String> body = new java.util.HashMap<>(Map.of("email", email, "password", PASSWORD, "nickname", "서퍼"));
		if (code != null) {
			body.put("verificationCode", code);
		}
		return mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
	}
}
