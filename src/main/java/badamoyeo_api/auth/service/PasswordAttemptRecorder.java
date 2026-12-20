package badamoyeo_api.auth.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import badamoyeo_api.auth.mapper.AuthMapper;

/**
 * 비밀번호 시도 기록을 바깥 트랜잭션과 따로 커밋한다.
 * 비밀번호가 틀리면 바깥 서비스는 예외를 던지고 롤백하므로, 같은 트랜잭션에서 센 횟수는 함께 사라진다.
 * REQUIRES_NEW 는 프록시를 거쳐야 적용되므로 PasswordVerifier 와 다른 빈으로 둔다.
 */
@Component
public class PasswordAttemptRecorder {
	private final AuthMapper authMapper;

	public PasswordAttemptRecorder(AuthMapper authMapper) {
		this.authMapper = authMapper;
	}

	/**
	 * 비밀번호를 비교하기 전에 시도 한 번을 먼저 센다. 몇 번째 시도인지 돌려주고, 잠겨 있으면 null 이다.
	 * 비교 전에 세야 동시에 보낸 요청들이 모두 잠금 확인을 통과해 한도보다 많이 대입하지 못한다.
	 * 바깥 트랜잭션은 시작할 때의 스냅숏을 읽으므로, 방금 센 횟수는 이 트랜잭션 안에서 읽는다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Integer reserve(Long userId, int maxFailures) {
		if (authMapper.reservePasswordAttempt(userId, maxFailures) == 0) {
			return null;
		}
		return authMapper.findPasswordFailureCount(userId);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void lock(Long userId, int lockMinutes) {
		authMapper.lockPassword(userId, lockMinutes);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void reset(Long userId) {
		authMapper.resetPasswordFailures(userId);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public Integer lockMinutesLeft(Long userId) {
		return authMapper.findPasswordLockMinutesLeft(userId);
	}
}
