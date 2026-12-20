package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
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

/**
 * 가입과 닉네임 변경은 "있는지 확인한 뒤 넣는다". 같은 값이 동시에 오면 둘 다 확인을 지나고
 * 늦은 쪽이 유니크 키에 걸려 DuplicateKeyException 이 났고, 사용자는 500 을 봤다.
 */
class ConcurrentSignupApiTest extends ApiIntegrationTest {
	private static final int CLICKS = 8;

	@Test
	void 같은_인증번호로_동시에_가입하면_하나만_된다() throws Exception {
		// 인증번호는 한 번만 쓰인다. 두 번 누르거나 여러 탭에서 보내도 계정은 하나만 생긴다.
		String email = emailOf("same");
		requestCode("/auth/signup/code", email);
		String code = mailbox.awaitCodeTo(email);

		List<MockHttpServletResponse> responses = runAtOnce(i -> mockMvc.perform(post("/auth/signup")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"email", email, "password", PASSWORD, "nickname", "서퍼" + i, "verificationCode", code))))
			.andReturn().getResponse());

		assertThat(responses).filteredOn(r -> r.getStatus() / 100 == 2).hasSize(1);
		assertThat(responses).filteredOn(r -> r.getStatus() / 100 != 2)
			.allSatisfy(r -> assertThat(r.getStatus()).isIn(400, 409));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isOne();
	}

	@Test
	void 같은_인증번호로_동시에_비밀번호를_바꾸면_하나만_된다() throws Exception {
		// 가입과 달리 막아 줄 UNIQUE 키가 없다. 인증번호를 쓴 것으로 표시하는 UPDATE 가 조건부여야 하나만 통과한다.
		signup("서퍼");
		String email = emailOf("서퍼");
		requestCode("/auth/password-reset/code", email);
		String code = mailbox.awaitCodeTo(email);

		List<MockHttpServletResponse> responses = runAtOnce(i -> mockMvc.perform(post("/auth/password-reset")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", email, "verificationCode", code,
					"newPassword", "new-password-" + i, "newPasswordConfirm", "new-password-" + i))))
			.andReturn().getResponse());

		assertThat(responses).filteredOn(r -> r.getStatus() == 200).hasSize(1);
		assertThat(responses).filteredOn(r -> r.getStatus() != 200).allSatisfy(r -> {
			assertThat(r.getStatus()).isEqualTo(400);
			assertThat(r.getContentAsString(StandardCharsets.UTF_8))
				.contains("인증번호가 올바르지 않거나 만료되었습니다. 인증번호를 다시 받아 주세요.");
		});
	}

	@Test
	void 같은_닉네임으로_동시에_바꾸면_하나만_되고_나머지는_409다() throws Exception {
		List<String> users = new ArrayList<>();
		for (int i = 0; i < CLICKS; i++) {
			users.add(signup("서퍼" + i));
		}

		List<MockHttpServletResponse> responses = runAtOnce(i -> mockMvc.perform(patch("/users/me")
				.header("Authorization", users.get(i))
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("nickname", "인기닉네임"))))
			.andReturn().getResponse());

		assertThat(responses).filteredOn(r -> r.getStatus() == 200).hasSize(1);
		assertThat(responses).filteredOn(r -> r.getStatus() != 200)
			.allSatisfy(r -> {
				assertThat(r.getStatus()).isEqualTo(409);
				assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("이미 사용 중인 닉네임입니다.");
			});
	}

	private interface Request {
		MockHttpServletResponse send(int index) throws Exception;
	}

	private List<MockHttpServletResponse> runAtOnce(Request request) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(CLICKS);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
		for (int i = 0; i < CLICKS; i++) {
			int index = i;
			Callable<MockHttpServletResponse> task = () -> {
				start.await();
				return request.send(index);
			};
			futures.add(pool.submit(task));
		}
		start.countDown();
		List<MockHttpServletResponse> responses = new ArrayList<>();
		for (Future<MockHttpServletResponse> future : futures) {
			responses.add(future.get());
		}
		pool.shutdown();
		return responses;
	}
}
