package badamoyeo_api.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.auth.dto.UserAuthInfo;

class JwtTokenProviderTest {
	private static final String SECRET = "test-only-secret-0123456789-abcdefghij";
	private static final String OTHER_SECRET = "another-test-secret-0123456789-abcdefg";

	/** 실제 application.properties 를 읽되, 개발자 PC에 설정된 JWT_SECRET 이 결과를 바꾸지 않게 환경변수는 뺀다. */
	private final ApplicationContextRunner application = new ApplicationContextRunner()
		.withInitializer(context -> context.getEnvironment().getPropertySources()
			.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withBean(ObjectMapper.class)
		.withBean(JwtTokenProvider.class);

	@Test
	void JWT_SECRET이_없으면_서버가_뜨지_않고_이유를_알려_준다() {
		application.run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_SECRET");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "only-31-bytes-long-secret-value"})
	void 비었거나_32바이트보다_짧은_비밀키는_거부한다(String secret) {
		application.withPropertyValues("JWT_SECRET=" + secret).run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("JWT_SECRET");
		});
	}

	@Test
	void 충분히_긴_비밀키가_있으면_뜨고_발급한_토큰을_읽는다() {
		application.withPropertyValues("JWT_SECRET=" + SECRET).run(context -> {
			assertThat(context).hasNotFailed();
			JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);

			AuthUser user = provider.parseAccessToken(provider.createAccessToken(user("USER")));

			assertThat(user.userId()).isEqualTo(7L);
			assertThat(user.role()).isEqualTo("USER");
		});
	}

	@Test
	void 다른_비밀키로_만든_관리자_토큰은_거부한다() {
		String forged = new JwtTokenProvider(new ObjectMapper(), OTHER_SECRET, 30).createAccessToken(user("ADMIN"));
		JwtTokenProvider provider = new JwtTokenProvider(new ObjectMapper(), SECRET, 30);

		assertThatThrownBy(() -> provider.parseAccessToken(forged))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("invalid access token");
	}

	private static UserAuthInfo user(String role) {
		return new UserAuthInfo(7L, "user@example.test", null, "tester", null, "LOCAL", role, "ACTIVE");
	}
}
