package badamoyeo_api.auth.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import org.junit.jupiter.api.Test;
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
import badamoyeo_api.auth.service.GoogleOAuthClient;
import badamoyeo_api.auth.service.KakaoOAuthClient;
import badamoyeo_api.auth.service.NaverOAuthClient;

/** 콜백은 브라우저가 직접 여는 주소다. 실패를 JSON 으로 답하면 사용자는 앱으로 돌아갈 방법이 없다. */
@WebMvcTest(value = AuthController.class, properties = "auth.oauth.success-redirect-uri=http://app.test/oauth/callback")
@AutoConfigureMockMvc(addFilters = false)
@Import(RefreshTokenCookies.class)
class OAuthCallbackTest {
	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuthService authService;
	@MockitoBean
	private GoogleOAuthClient googleOAuthClient;
	@MockitoBean
	private KakaoOAuthClient kakaoOAuthClient;
	@MockitoBean
	private NaverOAuthClient naverOAuthClient;
	@MockitoBean
	private JwtAuthenticationFilter jwtAuthenticationFilter;

	@Test
	void 성공하면_앱으로_돌아간다() throws Exception {
		when(authService.oauthLogin(any()))
			.thenReturn(new AuthResponse("access", "refresh", new AuthUserResponse(1L, "a@example.test", "서퍼", null)));

		mockMvc.perform(get("/auth/oauth/google/callback").param("code", "ok"))
			.andExpect(redirectedUrl("http://app.test/oauth/callback"));
	}

	@Test
	void 사용자가_취소하면_이유와_함께_앱으로_돌아간다() throws Exception {
		mockMvc.perform(get("/auth/oauth/kakao/callback").param("error", "access_denied"))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=cancelled"))
			.andExpect(header().doesNotExist("Set-Cookie"));
	}

	@Test
	void 다른_방법으로_가입한_이메일이면_이유를_구분한다() throws Exception {
		when(authService.oauthLogin(any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입됨"));

		mockMvc.perform(get("/auth/oauth/google/callback").param("code", "ok"))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=email_exists"));
	}

	@Test
	void 예상하지_못한_오류도_앱으로_돌아간다() throws Exception {
		when(naverOAuthClient.fetchUserInfo(any(), any())).thenThrow(new IllegalStateException("network"));

		mockMvc.perform(get("/auth/oauth/naver/callback").param("code", "ok"))
			.andExpect(redirectedUrl("http://app.test/oauth/callback?error=failed"));
	}
}
