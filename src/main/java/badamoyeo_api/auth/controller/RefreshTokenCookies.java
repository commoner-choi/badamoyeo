package badamoyeo_api.auth.controller;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * 로그인과 비밀번호 변경이 같은 쿠키를 내려 주도록 한곳에서 만든다.
 * 경로가 /auth 라서 화면은 토큰을 갱신하거나 로그아웃할 때만 이 쿠키를 보낸다.
 */
@Component
public class RefreshTokenCookies {
	private static final String NAME = "refreshToken";

	private final long refreshTokenDays;
	private final boolean secure;

	public RefreshTokenCookies(
		@Value("${auth.jwt.refresh-token-days}") long refreshTokenDays,
		@Value("${auth.refresh-token-cookie.secure:false}") boolean secure
	) {
		this.refreshTokenDays = refreshTokenDays;
		this.secure = secure;
	}

	public ResponseCookie issue(String refreshToken) {
		return build(refreshToken, Duration.ofDays(refreshTokenDays));
	}

	public ResponseCookie expire() {
		return build("", Duration.ZERO);
	}

	private ResponseCookie build(String value, Duration maxAge) {
		return ResponseCookie.from(NAME, value)
			.httpOnly(true)
			.secure(secure)
			.sameSite("Lax")
			.path("/auth")
			.maxAge(maxAge)
			.build();
	}
}
