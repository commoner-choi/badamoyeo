package badamoyeo_api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 제공자가 확인하지 않은 이메일을 저장하면, 남의 주소를 먼저 차지해 진짜 주인이 가입하지 못한다. */
class SocialEmailTest {
	@Test
	void 카카오가_확인한_이메일은_그대로_쓴다() throws Exception {
		assertThat(KakaoOAuthClient.toUserInfo(kakao(true, true)).email()).isEqualTo("someone@example.test");
	}

	@ParameterizedTest
	@CsvSource({"true,false", "false,true", "false,false"})
	void 카카오가_확인하지_않은_이메일은_대신_카카오_번호로_만든_주소를_쓴다(boolean valid, boolean verified) throws Exception {
		assertThat(KakaoOAuthClient.toUserInfo(kakao(valid, verified)).email()).isEqualTo("kakao_42@kakao.local");
	}

	@Test
	void 구글이_확인하지_않은_이메일로는_로그인하지_못한다() throws Exception {
		assertThat(GoogleOAuthClient.toUserInfo(google(true)).email()).isEqualTo("someone@example.test");
		assertThatThrownBy(() -> GoogleOAuthClient.toUserInfo(google(false))).isInstanceOf(ResponseStatusException.class);
	}

	private static JsonNode kakao(boolean valid, boolean verified) throws Exception {
		return new ObjectMapper().readTree("""
			{"id":42,"kakao_account":{"email":"someone@example.test","is_email_valid":%s,"is_email_verified":%s}}
			""".formatted(valid, verified));
	}

	private static JsonNode google(boolean verified) throws Exception {
		return new ObjectMapper().readTree("""
			{"sub":"42","email":"someone@example.test","email_verified":%s}
			""".formatted(verified));
	}
}
