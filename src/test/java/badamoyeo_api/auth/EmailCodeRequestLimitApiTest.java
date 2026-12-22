package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.support.ApiIntegrationTest;

@TestPropertySource(properties = "app.auth.email-code.per-ip-hourly=3")
class EmailCodeRequestLimitApiTest extends ApiIntegrationTest {

	@Test
	void 가입한_이메일인지_묻는_요청도_IP_한도에서_센다() throws Exception {
		// 전에는 이미 가입한 이메일이면 한도를 보기 전에 409 를 돌려줘, 주소 목록을 넣어 끝없이 확인할 수 있었다.
		jdbc.update("INSERT INTO users (email, password, nickname, provider) VALUES (?, 'x', '서퍼', 'LOCAL')", emailOf("서퍼"));

		for (int i = 0; i < 3; i++) {
			requestCode("/auth/signup/code", emailOf("서퍼")).andExpect(status().isConflict());
		}

		requestCode("/auth/signup/code", emailOf("서퍼")).andExpect(status().isTooManyRequests());
	}

	@ParameterizedTest
	@ValueSource(strings = {"a1<victim@example.test>", "a,victim@example.test", "\"a\"@example.test", "a@example", "a@exa mple.test"})
	void 메일_서버가_다른_주소로_읽을_수_있는_글자는_받지_않는다(String email) throws Exception {
		// "a1<victim@…>" 은 한도를 세는 글자는 매번 다르지만 메일은 모두 victim@… 으로 간다.
		requestCode("/auth/signup/code", email).andExpect(status().isBadRequest());

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM email_verification_codes", Integer.class)).isZero();
	}

	@Test
	void 더하기_꼬리표만_바꾼_주소는_같은_사람으로_센다() throws Exception {
		// a+1@…, a+2@… 를 모두 a@… 의 메일함에 넣는 메일 서비스가 많다.
		requestCodeFrom("10.0.0.7", "victim+1@example.test").andExpect(status().isNoContent());

		requestCodeFrom("10.0.0.7", "victim+2@example.test").andExpect(status().isTooManyRequests());
		requestCodeFrom("10.0.0.8", "victim@example.test").andExpect(status().isTooManyRequests());
	}

	/** IP 한도는 테스트끼리 이어지므로 다른 IP 에서 보낸다. */
	private ResultActions requestCodeFrom(String ip, String email) throws Exception {
		return mockMvc.perform(post("/auth/signup/code").contentType(MediaType.APPLICATION_JSON)
			.with(request -> {
				request.setRemoteAddr(ip);
				return request;
			})
			.content(objectMapper.writeValueAsString(Map.of("email", email))));
	}
}
