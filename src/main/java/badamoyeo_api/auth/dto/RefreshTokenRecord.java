package badamoyeo_api.auth.dto;

import java.time.LocalDateTime;

public record RefreshTokenRecord(
	Long id,
	Long userId,
	/** 한 번의 로그인에서 이어진 토큰들의 묶음. */
	String familyId,
	/** 실제로 로그인한 시각(서버 시각). 갱신해도 바뀌지 않는다. */
	LocalDateTime authenticatedAt,
	LocalDateTime expiresAt,
	Boolean revoked,
	/** 새 토큰으로 바꾼 시각. 아직 바꾸지 않았으면 null. */
	LocalDateTime rotatedAt
) {
}
