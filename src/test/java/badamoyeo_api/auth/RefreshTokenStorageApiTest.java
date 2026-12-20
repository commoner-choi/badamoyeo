package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import badamoyeo_api.auth.service.RefreshTokenSweeper;
import badamoyeo_api.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * 로그인 유지 토큰(refresh token)을 원문 그대로 DB 에 두면, DB 백업이나 조회 로그가 새어 나갔을 때
 * 남의 계정으로 14일 동안 로그인할 수 있다. 해시만 저장한다. 끝난 토큰은 계속 쌓이므로 매일 지운다.
 */
class RefreshTokenStorageApiTest extends ApiIntegrationTest {
	@Autowired
	private RefreshTokenSweeper sweeper;

	@Test
	void 원문이_아니라_해시를_저장하고_원문으로_로그인을_이어_간다() throws Exception {
		signup("서퍼");
		String raw = loginRefreshToken();

		List<String> stored = jdbc.queryForList("SELECT token_hash FROM refresh_tokens", String.class);
		assertThat(stored).doesNotContain(raw);
		assertThat(stored).contains(jdbc.queryForObject("SELECT SHA2(?, 256)", String.class, raw));
		mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refreshToken", raw))).andExpect(status().isOk());
	}

	@Test
	void 이관한_예전_토큰도_그대로_쓴다() throws Exception {
		// docs/refresh-token-hash.sql 은 기존 원문을 MySQL SHA2(token, 256) 으로 바꾼다. 서버의 해시와 같아야 한다.
		signup("서퍼");
		long userId = jdbc.queryForObject("SELECT id FROM users", Long.class);
		jdbc.update("INSERT INTO refresh_tokens (user_id, token_hash, family_id, authenticated_at, expires_at) VALUES (?, SHA2('old-raw-token', 256), UUID(), NOW(), ?)",
			userId, LocalDateTime.now().plusDays(1));

		mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refreshToken", "old-raw-token"))).andExpect(status().isOk());
	}

	@Test
	void 로그아웃한_토큰은_쓸_수_없다() throws Exception {
		signup("서퍼");
		Cookie cookie = new Cookie("refreshToken", loginRefreshToken());

		mockMvc.perform(post("/auth/logout").cookie(cookie)).andExpect(status().is2xxSuccessful());

		mockMvc.perform(post("/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
	}

	@Test
	void 만료되거나_끊긴_토큰만_지운다() throws Exception {
		signup("서퍼");
		long userId = jdbc.queryForObject("SELECT id FROM users", Long.class);
		jdbc.update("DELETE FROM refresh_tokens");
		insertToken(userId, "expired", LocalDateTime.now().minusMinutes(1), false);
		insertToken(userId, "revoked", LocalDateTime.now().plusDays(1), true);
		insertToken(userId, "alive", LocalDateTime.now().plusDays(1), false);

		sweeper.sweep();

		assertThat(jdbc.queryForList("SELECT token_hash FROM refresh_tokens", String.class))
			.containsExactly(jdbc.queryForObject("SELECT SHA2('alive', 256)", String.class));
	}

	private void insertToken(long userId, String raw, LocalDateTime expiresAt, boolean revoked) {
		jdbc.update("INSERT INTO refresh_tokens (user_id, token_hash, family_id, authenticated_at, expires_at, revoked) VALUES (?, SHA2(?, 256), UUID(), NOW(), ?, ?)",
			userId, raw, expiresAt, revoked);
	}

	private String loginRefreshToken() throws Exception {
		Cookie cookie = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", emailOf("서퍼"), "password", PASSWORD))))
			.andExpect(status().isOk())
			.andReturn().getResponse().getCookie("refreshToken");
		assertThat(cookie).isNotNull();
		return cookie.getValue();
	}
}
