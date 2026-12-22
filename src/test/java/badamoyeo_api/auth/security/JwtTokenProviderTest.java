package badamoyeo_api.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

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

			AuthUser user = provider.parseAccessToken(provider.createAccessToken(user("USER"), Instant.now()));

			assertThat(user.userId()).isEqualTo(7L);
		});
	}

	@Test
	void 다른_비밀키로_만든_관리자_토큰은_거부한다() {
		String forged = new JwtTokenProvider(OTHER_SECRET, 30).createAccessToken(user("ADMIN"), Instant.now());
		JwtTokenProvider provider = new JwtTokenProvider(SECRET, 30);

		assertThatThrownBy(() -> provider.parseAccessToken(forged))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("로그인 정보가 올바르지 않습니다.");
	}

	@Test
	void 서명을_뺀_토큰은_거부한다() {
		Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
		String unsigned = encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "."
			+ encoder.encodeToString("{\"sub\":\"1\",\"exp\":4102444800}".getBytes(StandardCharsets.UTF_8)) + ".";

		assertThatThrownBy(() -> new JwtTokenProvider(SECRET, 30).parseAccessToken(unsigned))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("로그인 정보가 올바르지 않습니다.");
	}

	@Test
	void 기한이_지난_토큰은_1초도_더_받지_않는다() throws Exception {
		long now = Instant.now().getEpochSecond();
		String expired = signed(Map.of("sub", "7", "ver", 0, "iat", now - 1801, "exp", now - 1));

		assertThatThrownBy(() -> new JwtTokenProvider(SECRET, 30).parseAccessToken(expired))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("로그인이 만료되었습니다.");
	}

	@Test
	void 토큰에_이메일과_닉네임과_권한을_적지_않는다() {
		String token = new JwtTokenProvider(SECRET, 30).createAccessToken(user("ADMIN"), Instant.now());
		String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);

		assertThat(payload).contains("\"sub\":\"7\"").doesNotContain("example.test", "tester", "ADMIN");
	}

	@Test
	void 발급한_토큰에는_토큰_버전이_들어_있다() {
		JwtTokenProvider provider = new JwtTokenProvider(SECRET, 30);

		assertThat(provider.parseAccessToken(provider.createAccessToken(user("USER", 3), Instant.now())).tokenVersion()).isEqualTo(3);
	}

	@Test
	void 버전이_없는_예전_토큰은_0번으로_읽는다() throws Exception {
		// 배포 직전에 발급된 토큰도 만료될 때까지는 쓸 수 있어야 한다. 컬럼 기본값이 0이다.
		long now = Instant.now().getEpochSecond();
		String legacy = signed(Map.of("sub", "7", "email", "user@example.test", "nickname", "tester", "role", "USER",
			"iat", now, "exp", now + 600));

		assertThat(new JwtTokenProvider(SECRET, 30).parseAccessToken(legacy).tokenVersion()).isZero();
	}

	private static String signed(Map<String, Object> payload) throws Exception {
		Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
		ObjectMapper objectMapper = new ObjectMapper();
		String unsigned = encoder.encodeToString(objectMapper.writeValueAsBytes(Map.of("alg", "HS256", "typ", "JWT")))
			+ "." + encoder.encodeToString(objectMapper.writeValueAsBytes(payload));
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return unsigned + "." + encoder.encodeToString(mac.doFinal(unsigned.getBytes(StandardCharsets.UTF_8)));
	}

	private static UserAuthInfo user(String role) {
		return user(role, 0);
	}

	private static UserAuthInfo user(String role, int tokenVersion) {
		return new UserAuthInfo(7L, "user@example.test", null, "tester", null, "LOCAL", role, "ACTIVE", tokenVersion);
	}
}
