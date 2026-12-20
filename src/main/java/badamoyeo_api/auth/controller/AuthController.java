package badamoyeo_api.auth.controller;

import org.springframework.web.bind.annotation.ResponseStatus;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import badamoyeo_api.auth.service.PasswordResetService;
import badamoyeo_api.auth.dto.PasswordResetRequest;
import badamoyeo_api.auth.dto.EmailRequest;
import badamoyeo_api.auth.dto.AccessTokenResponse;
import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.LoginRequest;
import badamoyeo_api.auth.dto.LogoutRequest;
import badamoyeo_api.auth.dto.OAuthUserInfo;
import badamoyeo_api.auth.dto.SignupRequest;
import badamoyeo_api.auth.dto.TokenRefreshRequest;
import badamoyeo_api.auth.service.GoogleOAuthClient;
import badamoyeo_api.auth.service.KakaoOAuthClient;
import badamoyeo_api.auth.service.NaverOAuthClient;
import badamoyeo_api.auth.service.AuthService;

@RestController
public class AuthController {
	private static final Logger log = LoggerFactory.getLogger(AuthController.class);

	private final AuthService authService;
	private final PasswordResetService passwordResetService;
	private final GoogleOAuthClient googleOAuthClient;
	private final KakaoOAuthClient kakaoOAuthClient;
	private final NaverOAuthClient naverOAuthClient;
	private final String oauthSuccessRedirectUri;
	private final RefreshTokenCookies refreshTokenCookies;
	private final OAuthStateCookies oauthStateCookies;

	public AuthController(
		AuthService authService,
		PasswordResetService passwordResetService,
		GoogleOAuthClient googleOAuthClient,
		KakaoOAuthClient kakaoOAuthClient,
		NaverOAuthClient naverOAuthClient,
		@Value("${auth.oauth.success-redirect-uri:http://localhost:5173/oauth/callback}") String oauthSuccessRedirectUri,
		RefreshTokenCookies refreshTokenCookies,
		OAuthStateCookies oauthStateCookies
	) {
		this.authService = authService;
		this.passwordResetService = passwordResetService;
		this.googleOAuthClient = googleOAuthClient;
		this.kakaoOAuthClient = kakaoOAuthClient;
		this.naverOAuthClient = naverOAuthClient;
		this.oauthSuccessRedirectUri = oauthSuccessRedirectUri;
		this.refreshTokenCookies = refreshTokenCookies;
		this.oauthStateCookies = oauthStateCookies;
	}

	@PostMapping("/auth/signup/code")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void signupCode(@RequestBody(required = false) EmailRequest request, HttpServletRequest httpRequest) {
		authService.requestSignupCode(request == null ? null : request.email(), httpRequest.getRemoteAddr());
	}

	@PostMapping("/auth/password-reset/code")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void passwordResetCode(@RequestBody(required = false) EmailRequest request, HttpServletRequest httpRequest) {
		passwordResetService.requestCode(request == null ? null : request.email(), httpRequest.getRemoteAddr());
	}

	/** 비밀번호를 바꾸고 로그인과 같은 응답(액세스 토큰 + 로그인 유지 쿠키)을 준다. */
	@PostMapping("/auth/password-reset")
	public ResponseEntity<AccessTokenResponse> resetPassword(@RequestBody(required = false) PasswordResetRequest request) {
		return tokenResponseWithRefreshCookie(passwordResetService.reset(request));
	}

	@PostMapping("/auth/signup")
	public ResponseEntity<AccessTokenResponse> signup(@RequestBody SignupRequest request) {
		AuthResponse response = authService.signup(request);
		return tokenResponseWithRefreshCookie(response);
	}

	@PostMapping("/auth/login")
	public ResponseEntity<AccessTokenResponse> login(@RequestBody LoginRequest request) {
		AuthResponse response = authService.login(request);
		return tokenResponseWithRefreshCookie(response);
	}

	/** 새 로그인 유지 토큰을 받았으면 쿠키를 바꾼다. 다른 탭이 방금 바꾼 경우에는 액세스 토큰만 준다. */
	@PostMapping("/auth/refresh")
	public ResponseEntity<AccessTokenResponse> refresh(
		@RequestBody(required = false) TokenRefreshRequest request,
		@CookieValue(name = "refreshToken", required = false) String refreshTokenCookie
	) {
		AuthResponse response = authService.refresh(resolveRefreshToken(request, refreshTokenCookie));
		if (response.refreshToken() == null) {
			return ResponseEntity.ok(new AccessTokenResponse(response.accessToken(), response.user()));
		}
		return tokenResponseWithRefreshCookie(response);
	}

	@PostMapping("/auth/logout")
	public ResponseEntity<Void> logout(
		@RequestBody(required = false) LogoutRequest request,
		@CookieValue(name = "refreshToken", required = false) String refreshTokenCookie
	) {
		authService.logout(resolveRefreshToken(request, refreshTokenCookie));
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, refreshTokenCookies.expire().toString())
			.build();
	}

	@GetMapping("/auth/oauth/{provider}")
	public ResponseEntity<Void> oauthLogin(@PathVariable String provider) {
		String state = oauthStateCookies.newState();
		URI authorizationUri = authorizationUri(provider, state);
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(authorizationUri)
			.header(HttpHeaders.SET_COOKIE, oauthStateCookies.issue(state).toString())
			.build();
	}

	@GetMapping("/auth/oauth/{provider}/callback")
	public ResponseEntity<Void> oauthCallback(
		@PathVariable String provider,
		@RequestParam(required = false) String code,
		@RequestParam(required = false) String state,
		@CookieValue(name = OAuthStateCookies.NAME, required = false) String expectedState
	) {
		// 브라우저가 직접 여는 주소라 실패해도 JSON 대신 앱 화면으로 돌려보낸다.
		if (code == null) {
			return redirectToFrontendWithError("cancelled");
		}
		if (!oauthStateCookies.matches(expectedState, state)) {
			log.warn("OAuth state mismatch. provider={}", provider);
			return redirectToFrontendWithError("expired");
		}
		try {
			OAuthUserInfo oauthUser = fetchUserInfo(provider, code, state);
			return redirectToFrontend(authService.oauthLogin(oauthUser));
		} catch (RuntimeException exception) {
			log.warn("OAuth login failed. provider={}", provider, exception);
			boolean emailExists = exception instanceof ResponseStatusException failure
				&& HttpStatus.CONFLICT.equals(failure.getStatusCode());
			return redirectToFrontendWithError(emailExists ? "email_exists" : "failed");
		}
	}

	private URI authorizationUri(String provider, String state) {
		return switch (provider.toLowerCase()) {
			case "google" -> googleOAuthClient.authorizationUri(state);
			case "kakao" -> kakaoOAuthClient.authorizationUri(state);
			case "naver" -> naverOAuthClient.authorizationUri(state);
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 로그인 방법입니다.");
		};
	}

	private OAuthUserInfo fetchUserInfo(String provider, String code, String state) {
		return switch (provider.toLowerCase()) {
			case "google" -> googleOAuthClient.fetchUserInfo(code);
			case "kakao" -> kakaoOAuthClient.fetchUserInfo(code);
			case "naver" -> naverOAuthClient.fetchUserInfo(code, state);
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 로그인 방법입니다.");
		};
	}

	private ResponseEntity<Void> redirectToFrontend(AuthResponse response) {
		URI location = UriComponentsBuilder
			.fromUriString(oauthSuccessRedirectUri)
			.build()
			.encode()
			.toUri();
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(location)
			.header(HttpHeaders.SET_COOKIE, refreshTokenCookies.issue(response.refreshToken()).toString())
			.header(HttpHeaders.SET_COOKIE, oauthStateCookies.expire().toString())
			.build();
	}

	private ResponseEntity<Void> redirectToFrontendWithError(String error) {
		URI location = UriComponentsBuilder
			.fromUriString(oauthSuccessRedirectUri)
			.queryParam("error", error)
			.build()
			.encode()
			.toUri();
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(location)
			.header(HttpHeaders.SET_COOKIE, oauthStateCookies.expire().toString())
			.build();
	}

	private ResponseEntity<AccessTokenResponse> tokenResponseWithRefreshCookie(AuthResponse response) {
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, refreshTokenCookies.issue(response.refreshToken()).toString())
			.body(new AccessTokenResponse(response.accessToken(), response.user()));
	}

	private String resolveRefreshToken(TokenRefreshRequest request, String refreshTokenCookie) {
		if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
			return request.refreshToken();
		}
		return refreshTokenCookie;
	}

	private String resolveRefreshToken(LogoutRequest request, String refreshTokenCookie) {
		if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
			return request.refreshToken();
		}
		return refreshTokenCookie;
	}
}
