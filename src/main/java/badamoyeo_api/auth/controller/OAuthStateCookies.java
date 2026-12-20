package badamoyeo_api.auth.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * 소셜 로그인을 시작한 브라우저만 그 로그인을 끝낼 수 있게 한다.
 * state 를 확인하지 않으면 공격자가 자기 계정으로 받은 콜백 주소를 피해자에게 열게 해서
 * 피해자를 공격자 계정으로 로그인시킬 수 있다. 피해자가 올린 글과 사진은 공격자 계정에 쌓인다.
 * 소셜 서비스로 갔다가 돌아오는 요청은 사이트 밖에서 오는 최상위 GET 이라 SameSite=Lax 쿠키가 함께 온다.
 */
@Component
public class OAuthStateCookies {
	static final String NAME = "oauthState";
	private static final Duration LIFETIME = Duration.ofMinutes(10);
	private static final SecureRandom RANDOM = new SecureRandom();

	private final boolean secure;

	public OAuthStateCookies(@Value("${auth.refresh-token-cookie.secure:false}") boolean secure) {
		this.secure = secure;
	}

	public String newState() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public boolean matches(String cookieState, String returnedState) {
		if (cookieState == null || cookieState.isBlank() || returnedState == null) {
			return false;
		}
		return MessageDigest.isEqual(cookieState.getBytes(StandardCharsets.UTF_8), returnedState.getBytes(StandardCharsets.UTF_8));
	}

	public ResponseCookie issue(String state) {
		return build(state, LIFETIME);
	}

	/** 한 번 쓴 state 는 다시 쓰지 못하게 콜백에서 지운다. */
	public ResponseCookie expire() {
		return build("", Duration.ZERO);
	}

	private ResponseCookie build(String value, Duration maxAge) {
		return ResponseCookie.from(NAME, value)
			.httpOnly(true)
			.secure(secure)
			.sameSite("Lax")
			.path("/auth/oauth")
			.maxAge(maxAge)
			.build();
	}
}
