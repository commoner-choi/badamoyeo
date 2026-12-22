package badamoyeo_api.auth.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.auth.dto.UserAuthInfo;

/** 액세스 토큰을 만들고 읽는다. 서명과 검증은 Spring Security 의 JWT 구현(Nimbus)에 맡긴다. */
@Component
public class JwtTokenProvider {
	/** HS256 은 해시 출력(256비트)보다 짧은 키를 쓰면 안 된다. RFC 7518 3.2 */
	private static final int MIN_SECRET_BYTES = 32;
	private static final JwsHeader HEADER = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();

	private final JwtEncoder encoder;
	private final JwtDecoder decoder;
	private final Duration accessTokenLifetime;

	public JwtTokenProvider(
		@Value("${auth.jwt.secret}") String secret,
		@Value("${auth.jwt.access-token-minutes}") long accessTokenMinutes
	) {
		SecretKey key = requireStrongSecret(secret);
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		// 받는 알고리즘을 HS256 하나로 정한다. 토큰 헤더에 적힌 알고리즘을 그대로 믿지 않는다.
		NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		// 만드는 서버와 읽는 서버가 같아 시계 오차를 봐주지 않는다. 기본값은 만료 뒤에도 60초를 더 받아 준다.
		nimbusDecoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
		this.decoder = nimbusDecoder;
		this.accessTokenLifetime = Duration.ofMinutes(accessTokenMinutes);
	}

	/** 비밀키를 추측할 수 있으면 누구나 관리자의 번호로 토큰을 만들 수 있다. 그래서 시작할 때 막는다. */
	private static SecretKey requireStrongSecret(String secret) {
		byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
		if (secret.isBlank() || bytes.length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
				"JWT_SECRET 환경변수에 %d바이트 이상의 비밀키를 설정하세요. 예: openssl rand -base64 48".formatted(MIN_SECRET_BYTES));
		}
		return new SecretKeySpec(bytes, "HmacSHA256");
	}

	/**
	 * 토큰은 서명만 되어 있고 암호화되지 않아 누구나 내용을 읽을 수 있다. 그래서 이메일과 닉네임을 넣지 않는다.
	 *
	 * <p>authTime 은 사용자가 비밀번호나 소셜 인증으로 실제 로그인한 시각이다(OIDC 의 auth_time).
	 * 토큰을 갱신해도 바뀌지 않아, 탈퇴처럼 되돌릴 수 없는 일에 "최근에 로그인했는지"를 확인하는 데 쓴다.
	 */
	public String createAccessToken(UserAuthInfo user, Instant authTime) {
		Instant now = Instant.now();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
			.subject(user.userId().toString())
			.issuedAt(now)
			.expiresAt(now.plus(accessTokenLifetime))
			.claim("ver", user.tokenVersion());
		if (authTime != null) {
			claims.claim("auth_time", authTime.getEpochSecond());
		}
		return encoder.encode(JwtEncoderParameters.from(HEADER, claims.build())).getTokenValue();
	}

	public AuthUser parseAccessToken(String token) {
		Jwt jwt = decode(token);
		return new AuthUser(
			Long.valueOf(jwt.getSubject()),
			// 버전을 넣기 전에 발급한 토큰은 0번으로 본다. 컬럼 기본값과 같아 배포 직후에도 로그인이 풀리지 않는다.
			jwt.hasClaim("ver") ? jwt.<Number>getClaim("ver").intValue() : 0,
			// 이 값을 넣기 전에 발급한 토큰은 로그인 시각을 모른다. 그런 토큰은 최근 로그인이 필요한 일에 쓰지 못한다.
			jwt.getClaimAsInstant("auth_time")
		);
	}

	private Jwt decode(String token) {
		try {
			return decoder.decode(token);
		} catch (JwtValidationException exception) {
			// 서명은 맞지만 기한이 지났다.
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.", exception);
		} catch (JwtException exception) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다. 다시 로그인해 주세요.", exception);
		}
	}
}
