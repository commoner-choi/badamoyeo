package badamoyeo_api.auth.dto;

import java.time.Instant;

/** 액세스 토큰에서 읽은 값. 권한은 토큰에 없고 요청마다 DB 에서 읽는다. */
public record AuthUser(
	Long userId,
	int tokenVersion,
	/** 실제로 로그인한 시각. 모르면 null 이다. */
	Instant authTime
) {
}
