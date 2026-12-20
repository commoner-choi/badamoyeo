package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import badamoyeo_api.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * 전에는 로그인할 때 받은 로그인 유지 토큰을 14일 동안 그대로 썼다. 새어 나가면 훔친 사람도 14일 동안 로그인을
 * 이어 갈 수 있었고, 서버는 알 수 없었다. 이제 갱신할 때마다 새 토큰을 주고(회전), 이미 바꾼 토큰이 다시 오면
 * 누군가 복사해 쓰는 것으로 보고 그 로그인을 끊는다(재사용 감지).
 */
class RefreshTokenRotationApiTest extends ApiIntegrationTest {
	private static final String REUSED = "보안을 위해 로그아웃했습니다. 다시 로그인해 주세요.";

	@Test
	void 갱신할_때마다_새_토큰을_준다() throws Exception {
		Cookie first = login();

		Cookie second = refresh(first).getCookie("refreshToken");
		Cookie third = refresh(second).getCookie("refreshToken");

		assertThat(second).isNotNull();
		assertThat(third).isNotNull();
		assertThat(List.of(first.getValue(), second.getValue(), third.getValue())).doesNotHaveDuplicates();
	}

	@Test
	void 바꾼_토큰이_다시_오면_그_로그인을_모두_끊는다() throws Exception {
		Cookie stolen = login();
		MockHttpServletResponse rotated = refresh(stolen);
		String accessToken = objectMapper.readTree(rotated.getContentAsString()).get("accessToken").asText();
		passGracePeriod();

		mockMvc.perform(post("/auth/refresh").cookie(stolen))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value(REUSED));

		// 진짜 사용자가 받은 새 토큰도 끊고, 이미 준 액세스 토큰도 막는다. 누가 진짜인지 서버는 알 수 없다.
		mockMvc.perform(post("/auth/refresh").cookie(rotated.getCookie("refreshToken"))).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/users/me").header("Authorization", "Bearer " + accessToken)).andExpect(status().isUnauthorized());
	}

	@Test
	void 다른_기기의_로그인은_재사용_감지에_휘말리지_않는다() throws Exception {
		Cookie stolen = login();
		Cookie otherDevice = login();
		refresh(stolen);
		passGracePeriod();

		mockMvc.perform(post("/auth/refresh").cookie(stolen)).andExpect(status().isUnauthorized());

		mockMvc.perform(post("/auth/refresh").cookie(otherDevice)).andExpect(status().isOk());
	}

	@Test
	void 바꾼_직후_다른_탭이_예전_토큰으로_갱신하면_액세스_토큰만_준다() throws Exception {
		// 탭 두 개가 같은 쿠키로 거의 동시에 갱신하면 늦은 쪽은 이미 바뀐 토큰을 보낸다. 사용자를 내보내면 안 된다.
		Cookie shared = login();
		refresh(shared);

		MockHttpServletResponse late = refresh(shared);

		assertThat(objectMapper.readTree(late.getContentAsString()).get("accessToken").asText()).isNotBlank();
		assertThat(late.getCookie("refreshToken")).isNull();
	}

	@Test
	void 여러_탭이_같은_토큰으로_동시에_갱신해도_모두_로그인이_유지되고_새_토큰은_하나다() throws Exception {
		Cookie shared = login();

		List<MockHttpServletResponse> responses = runAtOnce(8, () -> mockMvc.perform(post("/auth/refresh").cookie(shared))
			.andReturn().getResponse());

		assertThat(responses).allSatisfy(response -> assertThat(response.getStatus()).isEqualTo(200));
		assertThat(responses).filteredOn(response -> response.getCookie("refreshToken") != null).hasSize(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Long.class)).isEqualTo(2);
	}

	@Test
	void 갱신해도_로그인한_시각과_만료일은_처음_로그인을_따른다() throws Exception {
		// 갱신은 로그인이 아니다. 만료일을 늘리면 계속 쓰는 한 영원히 로그인되고, 로그인 시각이 바뀌면 소셜 탈퇴의 본인 확인이 풀린다.
		Cookie first = login();
		LocalDateTime loggedInAt = LocalDateTime.now().minusDays(3).truncatedTo(ChronoUnit.SECONDS);
		LocalDateTime expiresAt = LocalDateTime.now().plusDays(11).truncatedTo(ChronoUnit.SECONDS);
		jdbc.update("UPDATE refresh_tokens SET authenticated_at = ?, expires_at = ?", loggedInAt, expiresAt);

		Cookie second = refresh(first).getCookie("refreshToken");

		Map<String, Object> row = jdbc.queryForMap(
			"SELECT authenticated_at, expires_at FROM refresh_tokens WHERE token_hash = SHA2(?, 256)", second.getValue());
		assertThat(row.get("authenticated_at")).isEqualTo(loggedInAt);
		assertThat(row.get("expires_at")).isEqualTo(expiresAt);
	}

	@Test
	void 로그아웃하면_이전에_받은_토큰도_함께_끊긴다() throws Exception {
		Cookie first = login();
		Cookie second = refresh(first).getCookie("refreshToken");
		long versionBefore = tokenVersion();

		mockMvc.perform(post("/auth/logout").cookie(second)).andExpect(status().isNoContent());

		mockMvc.perform(post("/auth/refresh").cookie(first)).andExpect(status().isUnauthorized());
		// 로그아웃한 토큰은 도둑맞은 것이 아니므로 다른 기기까지 끊지는 않는다.
		assertThat(tokenVersion()).isEqualTo(versionBefore);
	}

	private Cookie login() throws Exception {
		if (jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class) == 0) {
			signup("서퍼");
			jdbc.update("DELETE FROM refresh_tokens");
		}
		Cookie cookie = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", emailOf("서퍼"), "password", PASSWORD))))
			.andExpect(status().isOk())
			.andReturn().getResponse().getCookie("refreshToken");
		assertThat(cookie).isNotNull();
		return cookie;
	}

	private MockHttpServletResponse refresh(Cookie cookie) throws Exception {
		return mockMvc.perform(post("/auth/refresh").cookie(cookie)).andExpect(status().isOk()).andReturn().getResponse();
	}

	private void passGracePeriod() {
		jdbc.update("UPDATE refresh_tokens SET rotated_at = ? WHERE rotated_at IS NOT NULL", LocalDateTime.now().minusMinutes(5));
	}

	private long tokenVersion() {
		return jdbc.queryForObject("SELECT token_version FROM users", Long.class);
	}

	private List<MockHttpServletResponse> runAtOnce(int count, Callable<MockHttpServletResponse> request) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(count);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				futures.add(pool.submit(() -> {
					start.await();
					return request.call();
				}));
			}
			start.countDown();
			List<MockHttpServletResponse> responses = new ArrayList<>();
			for (Future<MockHttpServletResponse> future : futures) {
				responses.add(future.get());
			}
			return responses;
		} finally {
			pool.shutdown();
		}
	}
}
