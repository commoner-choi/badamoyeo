package badamoyeo_api.auth.service;

import java.util.function.Function;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 로그인, 비밀번호 변경, 탈퇴가 같은 비밀번호를 확인하므로 틀린 횟수도 계정 하나로 함께 센다.
 * 연속으로 5번 틀리면 15분 동안 맞는 비밀번호도 받지 않는다.
 * 서버가 여러 대여도, 다시 시작해도 같은 기준이 적용되게 횟수는 users 에 둔다.
 */
@Component
public class PasswordVerifier {
	static final int MAX_FAILURES = 5;
	static final int LOCK_MINUTES = 15;
	private static final int WARN_WHEN_LEFT = 2;

	private final PasswordEncoder passwordEncoder;
	private final PasswordAttemptRecorder recorder;

	public PasswordVerifier(PasswordEncoder passwordEncoder, PasswordAttemptRecorder recorder) {
		this.passwordEncoder = passwordEncoder;
		this.recorder = recorder;
	}

	/**
	 * 비밀번호가 맞으면 틀린 횟수를 지운다. 틀리면 wrongPassword 가 만든 예외를 던지고, 잠기면 429 를 던진다.
	 *
	 * @param wrongPassword 남은 횟수 안내(없으면 빈 문자열)를 받아 틀렸을 때 던질 예외를 만든다.
	 */
	public void verify(Long userId, String rawPassword, String encodedPassword,
		Function<String, ResponseStatusException> wrongPassword) {
		Integer attempt = recorder.reserve(userId, MAX_FAILURES);
		if (attempt == null) {
			throw locked(recorder.lockMinutesLeft(userId));
		}
		if (encodedPassword != null && passwordEncoder.matches(rawPassword, encodedPassword)) {
			recorder.reset(userId);
			return;
		}
		if (attempt >= MAX_FAILURES) {
			recorder.lock(userId, LOCK_MINUTES);
			throw locked(LOCK_MINUTES);
		}
		int left = MAX_FAILURES - attempt;
		throw wrongPassword.apply(left <= WARN_WHEN_LEFT
			? " %d번 더 틀리면 %d분 동안 비밀번호를 입력할 수 없습니다.".formatted(left, LOCK_MINUTES)
			: "");
	}

	private ResponseStatusException locked(Integer minutesLeft) {
		if (minutesLeft == null) {
			// 잠기기 직전에 동시에 들어온 요청들이다. 앞선 요청의 결과가 나오면 잠기거나 풀린다.
			return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "비밀번호 확인 요청이 몰렸습니다. 잠시 뒤에 다시 시도해 주세요.");
		}
		return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
			"비밀번호를 %d번 틀려 잠시 막았습니다. %d분 뒤에 다시 시도해 주세요.".formatted(MAX_FAILURES, minutesLeft));
	}
}
