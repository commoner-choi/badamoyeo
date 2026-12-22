package badamoyeo_api.auth.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import badamoyeo_api.auth.dto.EmailCodeState;
import badamoyeo_api.auth.mapper.EmailCodeMapper;

/**
 * 인증번호를 틀린 횟수를 바깥 트랜잭션과 따로 커밋한다. 틀리면 바깥은 예외로 롤백하므로 같은 트랜잭션에서 세면 사라진다.
 * REQUIRES_NEW 는 프록시를 거쳐야 적용되므로 EmailCodeService 와 다른 빈으로 둔다(PasswordAttemptRecorder 와 같은 이유).
 */
@Component
public class EmailCodeAttemptRecorder {
	private final EmailCodeMapper emailCodeMapper;

	public EmailCodeAttemptRecorder(EmailCodeMapper emailCodeMapper) {
		this.emailCodeMapper = emailCodeMapper;
	}

	/**
	 * 번호 줄을 잠그고 한도를 본 뒤, 틀렸을 때만 횟수를 올린다. 맞는 번호를 여러 번 눌러도 틀린 것으로 세지 않는다.
	 * 잠그지 않으면 한꺼번에 보낸 여러 번호가 모두 횟수가 오르기 전 값을 읽어 한도보다 많이 대입할 수 있다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Attempt record(Long codeId, boolean correct, int maxAttempts) {
		EmailCodeState state = emailCodeMapper.lockState(codeId);
		if (state == null || state.used()) {
			// 줄이 없으면 쓴 번호를 치우는 정기 작업이 방금 지운 것이다.
			return new Attempt(Result.USED, 0);
		}
		if (state.attempts() >= maxAttempts) {
			return new Attempt(Result.EXHAUSTED, 0);
		}
		if (correct) {
			return new Attempt(Result.CORRECT, maxAttempts - state.attempts());
		}
		emailCodeMapper.increaseAttempts(codeId);
		return new Attempt(Result.WRONG, maxAttempts - state.attempts() - 1);
	}

	public enum Result { CORRECT, WRONG, USED, EXHAUSTED }

	/** left 는 앞으로 더 틀릴 수 있는 횟수다. */
	public record Attempt(Result result, int left) {
	}
}
