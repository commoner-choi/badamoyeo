package badamoyeo_api.auth.dto;

import java.time.Instant;

public record AuthUser(
	Long userId,
	String email,
	String nickname,
	String role,
	int tokenVersion,
	/** 실제로 로그인한 시각. 모르면 null 이다. */
	Instant authTime
) {
}
