package badamoyeo_api.auth.dto;

import java.time.LocalDateTime;

public record EmailCodeRow(
	Long id,
	String codeHash,
	LocalDateTime expiresAt
) {
}
