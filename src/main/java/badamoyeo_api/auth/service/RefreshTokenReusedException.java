package badamoyeo_api.auth.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 이미 새 토큰으로 바꾼 로그인 유지 토큰이 다시 왔다. 진짜 사용자와 훔친 사람 중 누가 보냈는지 알 수 없으므로 그 로그인을 끊는다.
 * 끊은 것은 남아야 하므로, 이 예외로는 트랜잭션을 되돌리지 않는다(AuthService.refresh 의 noRollbackFor).
 */
public class RefreshTokenReusedException extends ResponseStatusException {
	public RefreshTokenReusedException() {
		super(HttpStatus.UNAUTHORIZED, "보안을 위해 로그아웃했습니다. 다시 로그인해 주세요.");
	}
}
