package badamoyeo_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.OAuthUserInfo;
import badamoyeo_api.auth.service.AuthService;
import badamoyeo_api.support.ApiIntegrationTest;

/** 카카오·네이버·구글에서 사용자 정보를 받은 뒤의 가입과 로그인을 진짜 DB 로 확인한다. */
class SocialLoginApiTest extends ApiIntegrationTest {
	@Autowired
	private AuthService authService;

	@Test
	void 처음이면_비밀번호_없는_계정을_만들고_다음부터는_같은_계정으로_로그인한다() throws Exception {
		OAuthUserInfo kakaoUser = new OAuthUserInfo("KAKAO", "kakao-1", emailOf("kakao"), "서퍼", null);

		AuthResponse first = authService.oauthLogin(kakaoUser);
		AuthResponse second = authService.oauthLogin(kakaoUser);

		assertThat(second.user().userId()).isEqualTo(first.user().userId());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE password IS NULL", Integer.class)).isOne();
		mockMvc.perform(get("/users/me").header("Authorization", "Bearer " + second.accessToken()))
			.andExpect(jsonPath("$.provider").value("KAKAO"))
			.andExpect(jsonPath("$.nickname").value("서퍼"));
	}

	@Test
	void 이미_이메일로_가입한_주소면_소셜_계정을_따로_만들지_않는다() throws Exception {
		signup("surfer");

		assertThatThrownBy(() -> authService.oauthLogin(new OAuthUserInfo("GOOGLE", "google-1", emailOf("surfer"), "다른 이름", null)))
			.isInstanceOfSatisfying(ResponseStatusException.class,
				exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isOne();
	}
}
