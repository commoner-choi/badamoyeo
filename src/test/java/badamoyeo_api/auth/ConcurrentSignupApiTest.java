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
	void 같은_이메일로_동시에_가입하면_하나만_되고_나머지는_409다() throws Exception {
		List<MockHttpServletResponse> responses = runAtOnce(i -> mockMvc.perform(post("/auth/signup")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"email", "same@example.test", "password", PASSWORD, "nickname", "서퍼" + i))))
			.andReturn().getResponse());

		assertThat(responses).filteredOn(r -> r.getStatus() / 100 == 2).hasSize(1);
		assertThat(responses).filteredOn(r -> r.getStatus() != 409 && r.getStatus() / 100 != 2).isEmpty();
		assertThat(responses).filteredOn(r -> r.getStatus() == 409)
			.allSatisfy(r -> assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("이미 가입된 이메일입니다."));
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
