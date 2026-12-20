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
	 * 비교하기 전에 시도 한 번을 센다. 세지 못했으면 이미 쓰였거나 한도를 넘은 것이다.
	 * 상태는 이 새 트랜잭션에서 읽는다. 바깥 트랜잭션은 처음 읽은 시점의 스냅숏을 보므로 방금 다른 요청이 쓴 것을 모른다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Attempt reserve(Long codeId, int maxAttempts) {
		boolean counted = emailCodeMapper.reserveAttempt(codeId, maxAttempts) == 1;
		EmailCodeState state = emailCodeMapper.findState(codeId);
		return new Attempt(counted, state.used(), state.attempts());
	}

	/** counted 가 true 면 number 번째 시도다. */
	public record Attempt(boolean counted, boolean used, int number) {
	}
}
