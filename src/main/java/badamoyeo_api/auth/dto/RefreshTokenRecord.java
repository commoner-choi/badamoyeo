package badamoyeo_api.auth.dto;

import java.time.LocalDateTime;

public record RefreshTokenRecord(
	Long id,
	Long userId,
	LocalDateTime expiresAt,
	Boolean revoked
) {
}
