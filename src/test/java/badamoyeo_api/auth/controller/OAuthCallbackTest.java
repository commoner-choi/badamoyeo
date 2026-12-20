package badamoyeo_api.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import java.net.URI;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.AuthUserResponse;
import badamoyeo_api.auth.security.JwtAuthenticationFilter;
import badamoyeo_api.auth.service.AuthService;
import badamoyeo_api.auth.service.PasswordResetService;
import badamoyeo_api.auth.service.GoogleOAuthClient;
import badamoyeo_api.auth.service.KakaoOAuthClient;
import badamoyeo_api.auth.service.NaverOAuthClient;

/** 콜백은 브라우저가 직접 여는 주소다. 실패를 JSON 으로 답하면 사용자는 앱으로 돌아갈 방법이 없다. */
@WebMvcTest(value = AuthController.class, properties = "auth.oauth.success-redirect-uri=http://app.test/oauth/callback")
@AutoConfigureMockMvc(addFilters = false)
@Import({RefreshTokenCookies.class, OAuthStateCookies.class})
class OAuthCallbackTest {
	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuthService authService;
	@MockitoBean
	private PasswordResetService passwordResetService;
	@MockitoBean
	private GoogleOAuthClient googleOAuthClient;
	@MockitoBean
	private KakaoOAuthClient kakaoOAuthClient;
	@MockitoBean
	private NaverOAuthClient naverOAuthClient;
	@MockitoBean
	private JwtAuthenticationFilter jwtAuthenticationFilter;

	private static final String STATE = "state-from-this-browser";

	@Test
	void 로그인을_시작하면_같은_state를_쿠키와_제공자_주소에_넣는다() throws Exception {
		ArgumentCaptor<String> state = ArgumentCaptor.forClass(String.class);
		when(googleOAuthClient.authorizationUri(state.capture())).thenReturn(URI.create("https://accounts.test/auth"));

		Cookie cookie = mockMvc.perform(get("/auth/oauth/google"))
			.andExpect(redirectedUrl("https://accounts.test/auth"))
			.andReturn().getResponse().getCookie("oauthState");

		assertThat(cookie).isNotNull();
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getPath()).isEqualTo("/auth/oauth");
		assertThat(cookie.getValue()).hasSizeGreaterThanOrEqualTo(32).isEqualTo(state.getValue());
	}

	@Test
	void 성공하면_앱으로_돌아간다() throws Exception {
		when(authService.oauthLogin(any()))
			.thenReturn(new AuthResponse("access", "refresh", new AuthUserResponse(1L, "a@example.test", "서퍼", null)));

		mockMvc.perform(callback("google", STATE).cookie(new Cookie("oauthState", STATE)))
			.andExpect(redirectedUrl("http://app.test/oauth/callback"));
	}

	/**
	 * 공격자가 자기 계정으로 받은 code 를 피해자에게 열게 하면, 피해자 브라우저가 공격자 계정으로 로그인된다.
	 * 로그인을 시작한 브라우저에만 있는 state 쿠키가 콜백의 state 와 같아야 로그인시킨다.
	 */
	@Test
	void 이_브라우저에서_시작하지_않은_로그인은_받지_않는다() throws Exception {
		mockMvc.perform(callback("google", STATE))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=expired"));
		mockMvc.perform(callback("kakao", "attacker-state").cookie(new Cookie("oauthState", STATE)))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=expired"));

		verify(googleOAuthClient, never()).fetchUserInfo(anyString());
		verify(kakaoOAuthClient, never()).fetchUserInfo(anyString());
		verify(authService, never()).oauthLogin(any());
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder callback(String provider, String state) {
		return get("/auth/oauth/" + provider + "/callback").param("code", "ok").param("state", state);
	}

	@Test
	void 사용자가_취소하면_이유와_함께_앱으로_돌아간다() throws Exception {
		mockMvc.perform(get("/auth/oauth/kakao/callback").param("error", "access_denied"))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=cancelled"))
			.andExpect(cookie().doesNotExist("refreshToken"));
	}

	@Test
	void 다른_방법으로_가입한_이메일이면_이유를_구분한다() throws Exception {
		when(authService.oauthLogin(any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입됨"));

		mockMvc.perform(callback("google", STATE).cookie(new Cookie("oauthState", STATE)))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=email_exists"));
	}

	@Test
	void 예상하지_못한_오류도_앱으로_돌아간다() throws Exception {
		when(naverOAuthClient.fetchUserInfo(any(), any())).thenThrow(new IllegalStateException("network"));

		mockMvc.perform(callback("naver", STATE).cookie(new Cookie("oauthState", STATE)))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=failed"));
	}
}
