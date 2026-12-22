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
	void 틀린_인증번호를_동시에_보내도_5번까지만_대입된다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");
		storeCode("PASSWORD_RESET", email, "123456");

		// 여덟 개가 한꺼번에 와도 모두 횟수가 오르기 전 값을 보고 지나가면 안 된다.
		runAtOnce(i -> mockMvc.perform(post("/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", email, "verificationCode", "00000" + i,
					"newPassword", "new-password-1", "newPasswordConfirm", "new-password-1"))))
			.andReturn().getResponse());

		assertThat(jdbc.queryForObject("SELECT MAX(attempts) FROM email_verification_codes WHERE purpose = 'PASSWORD_RESET'", Integer.class))
			.isEqualTo(5);
		MockHttpServletResponse correct = mockMvc.perform(post("/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", email, "verificationCode", "123456",
					"newPassword", "new-password-1", "newPasswordConfirm", "new-password-1"))))
			.andReturn().getResponse();
		assertThat(correct.getStatus()).isEqualTo(400);
	}

	@Test
	void 틀린_비밀번호를_동시에_보내도_5번까지만_대입된다() throws Exception {
		signup("서퍼");
		String email = emailOf("서퍼");

		List<MockHttpServletResponse> responses = runAtOnce(i -> login(email, "wrong-password-" + i));

		// 다섯 번째로 틀린 요청부터는 429 다.
		assertThat(responses).filteredOn(r -> r.getStatus() == 401).hasSizeLessThanOrEqualTo(4);
		assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(401, 429);
		assertThat(login(email, PASSWORD).getStatus()).isEqualTo(429);
	}

	private MockHttpServletResponse login(String email, String password) throws Exception {
		return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", email, "password", password)))).andReturn().getResponse();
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

	@Test
	void 서로_다른_사람이_동시에_인증번호를_받아도_모두_받는다() throws Exception {
		// 예전 번호를 무효로 만드는 UPDATE 가 바꿀 줄이 없으면 빈자리(갭)를 잠근다. 둘이 같은 빈자리를 잠그고
		// 서로 상대의 자리에 넣으려다 데드락이 나서, 표가 거의 빈 평소에 한 사람이 500 을 받았다.
		for (int round = 0; round < 5; round++) {
			String prefix = "r" + round + "u";
			List<MockHttpServletResponse> responses = runAtOnce(i ->
				requestCode("/auth/signup/code", emailOf(prefix + i)).andReturn().getResponse());

			assertThat(responses).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(204));
		}
	}
}
