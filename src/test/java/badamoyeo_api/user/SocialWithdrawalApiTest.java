package badamoyeo_api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.auth.dto.UserAuthInfo;
import badamoyeo_api.auth.security.JwtTokenProvider;
import badamoyeo_api.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * 소셜 계정은 비밀번호가 없어, 전에는 액세스 토큰만 있으면 탈퇴할 수 있었다. 토큰이 새면 계정과 글이 모두 지워진다.
 * 로그인한 지(소셜 인증을 마친 지) 10분이 지나면 다시 로그인한 뒤에 탈퇴하게 한다.
 * 토큰 갱신은 로그인이 아니므로, 갱신한 토큰도 처음 로그인한 시각을 이어받는다.
 */
class SocialWithdrawalApiTest extends ApiIntegrationTest {
	private static final String NEED_LOGIN = "보안을 위해 다시 로그인한 뒤 탈퇴해 주세요.";

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@Test
	void 방금_로그인한_소셜_계정은_탈퇴할_수_있다() throws Exception {
		UserAuthInfo user = socialUser();

		withdraw(tokenOf(user, Instant.now())).andExpect(status().isNoContent());

		assertThat(userCount()).isZero();
	}

	@Test
	void 로그인한_지_오래된_소셜_계정은_다시_로그인해야_한다() throws Exception {
		UserAuthInfo user = socialUser();

		withdraw(tokenOf(user, Instant.now().minus(Duration.ofMinutes(11))))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.message").value(NEED_LOGIN));

		assertThat(userCount()).isOne();
	}

	@Test
	void 토큰을_갱신해도_로그인한_시각은_그대로다() throws Exception {
		UserAuthInfo user = socialUser();
		jdbc.update("INSERT INTO refresh_tokens (user_id, token_hash, family_id, authenticated_at, expires_at) VALUES (?, SHA2('old-login', 256), UUID(), ?, ?)",
			user.userId(), LocalDateTime.now().minusMinutes(30), LocalDateTime.now().plusDays(1));
		String refreshed = objectMapper.readTree(mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refreshToken", "old-login")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString()).get("accessToken").asText();

		withdraw("Bearer " + refreshed).andExpect(status().isForbidden());
	}

	@Test
	void 로그인_시각이_없는_예전_토큰도_다시_로그인해야_한다() throws Exception {
		UserAuthInfo user = socialUser();

		withdraw(tokenOf(user, null)).andExpect(status().isForbidden());
	}

	private UserAuthInfo socialUser() {
		jdbc.update("INSERT INTO users (email, nickname, provider, provider_id) VALUES ('g@check.test', '구글사용자', 'GOOGLE', 'g-1')");
		long id = jdbc.queryForObject("SELECT id FROM users", Long.class);
		return new UserAuthInfo(id, "g@check.test", null, "구글사용자", null, "GOOGLE", "USER", "ACTIVE", 0);
	}

	private String tokenOf(UserAuthInfo user, Instant authTime) {
		return "Bearer " + jwtTokenProvider.createAccessToken(user, authTime);
	}

	private ResultActions withdraw(String authorization) throws Exception {
		return mockMvc.perform(delete("/users/me").header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON).content("{}"));
	}

	private long userCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE'", Long.class);
	}
}
