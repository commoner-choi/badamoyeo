package badamoyeo_api.auth.dto;

import java.time.LocalDateTime;

public record RefreshTokenRecord(
	Long id,
	Long userId,
	LocalDateTime expiresAt,
	Boolean revoked,
	/** 이 토큰을 받은 로그인의 시각(서버 시각). */
	LocalDateTime createdAt
) {
}
