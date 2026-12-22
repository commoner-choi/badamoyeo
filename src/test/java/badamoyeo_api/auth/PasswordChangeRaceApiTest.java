package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.auth.dto.LoginRequest;
import badamoyeo_api.auth.service.AuthService;
import badamoyeo_api.auth.service.PasswordVerifier;
import badamoyeo_api.support.ApiIntegrationTest;
import badamoyeo_api.user.dto.UserPasswordChangeRequest;
import badamoyeo_api.user.service.UserService;

/** 비밀번호를 바꾸면 모든 기기의 로그인이 끊겨야 한다. 바꾸는 순간에 겹친 요청도 예외가 아니다. */
class PasswordChangeRaceApiTest extends ApiIntegrationTest {
	@Autowired
	private AuthService authService;
	@Autowired
	private UserService userService;
	@MockitoSpyBean
	private PasswordVerifier passwordVerifier;

	private long userId;

	@BeforeEach
	void user() throws Exception {
		signup("surfer");
		userId = jdbc.queryForObject("SELECT id FROM users", Long.class);
	}

	/** 옛 비밀번호를 확인한 직후, 토큰을 저장하기 전에 비밀번호가 바뀌는 순서를 그대로 만든다. */
	@Test
	void 옛_비밀번호로_로그인하는_사이에_비밀번호가_바뀌면_로그인되지_않는다() {
		AtomicBoolean changed = new AtomicBoolean();
		doAnswer(call -> {
			Object result = call.callRealMethod();
			if (changed.compareAndSet(false, true)) {
				changePassword(PASSWORD, "brand-new-password");
			}
			return result;
		}).when(passwordVerifier).verify(any(), any(), any(), any());

		assertUnauthorized(() -> authService.login(new LoginRequest(emailOf("surfer"), PASSWORD)));

		// 비밀번호를 바꾼 기기에 준 로그인 하나만 남는다.
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE revoked = 0", Integer.class)).isEqualTo(1);
	}

	/** 갱신은 토큰을, 비밀번호 변경은 사용자를 먼저 잠가 서로 기다렸다. 갱신하던 기기는 401 대신 500 을 받았다. */
	@Test
	void 다른_기기가_토큰을_갱신하는_중에_비밀번호를_바꿔도_데드락이_나지_않는다() throws Exception {
		ExecutorService otherDevice = Executors.newSingleThreadExecutor();
		String password = PASSWORD;
		for (int round = 0; round < 10; round++) {
			String first = authService.login(new LoginRequest(emailOf("surfer"), password)).refreshToken();
			CountDownLatch refreshing = new CountDownLatch(1);
			Future<?> refreshes = otherDevice.submit(() -> {
				String token = first;
				while (true) {
					token = authService.refresh(token).refreshToken();
					refreshing.countDown();
				}
			});
			refreshing.await();

			String next = "next-password-" + round;
			changePassword(password, next);
			password = next;

			assertThatThrownBy(refreshes::get).cause().isInstanceOfSatisfying(ResponseStatusException.class,
				exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
		}
		otherDevice.shutdown();
	}

	private void changePassword(String current, String next) {
		userService.changePassword(userId, new UserPasswordChangeRequest(current, next, next));
	}

	private static void assertUnauthorized(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
	}

	@Test
	void 같은_비밀번호로_동시에_온_두_번째_변경은_앞선_변경을_덮지_않는다() {
		AtomicBoolean changed = new AtomicBoolean();
		doAnswer(call -> {
			Object result = call.callRealMethod();
			if (changed.compareAndSet(false, true)) {
				changePassword(PASSWORD, "owner-password");
			}
			return result;
		}).when(passwordVerifier).verify(any(), any(), any(), any());

		assertUnauthorized(() -> changePassword(PASSWORD, "thief-password"));

		assertThat(authService.login(new LoginRequest(emailOf("surfer"), "owner-password")).accessToken()).isNotBlank();
	}
}
