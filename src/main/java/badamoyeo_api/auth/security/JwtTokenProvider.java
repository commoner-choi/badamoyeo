package badamoyeo_api.auth.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.auth.dto.UserAuthInfo;

@Component
public class JwtTokenProvider {
	private static final Base64.Encoder BASE64_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
	private static final Base64.Decoder BASE64_URL_DECODER = Base64.getUrlDecoder();
	private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
	};
	/** HS256 은 해시 출력(256비트)보다 짧은 키를 쓰면 안 된다. RFC 7518 3.2 */
	private static final int MIN_SECRET_BYTES = 32;

	private final ObjectMapper objectMapper;
	private final byte[] secret;
	private final long accessTokenSeconds;

	public JwtTokenProvider(
		ObjectMapper objectMapper,
		@Value("${auth.jwt.secret}") String secret,
		@Value("${auth.jwt.access-token-minutes}") long accessTokenMinutes
	) {
		this.objectMapper = objectMapper;
		this.secret = requireStrongSecret(secret);
		this.accessTokenSeconds = accessTokenMinutes * 60;
	}

	/** 토큰의 role 을 그대로 권한으로 쓰므로, 비밀키를 추측할 수 있으면 누구나 관리자가 된다. 그래서 시작할 때 막는다. */
	private static byte[] requireStrongSecret(String secret) {
		if (secret.isBlank() || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
				"JWT_SECRET 환경변수에 %d바이트 이상의 비밀키를 설정하세요. 예: openssl rand -base64 48".formatted(MIN_SECRET_BYTES));
		}
		return secret.getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * authTime 은 사용자가 비밀번호나 소셜 인증으로 실제 로그인한 시각이다(OIDC 의 auth_time).
	 * 토큰을 갱신해도 바뀌지 않아, 탈퇴처럼 되돌릴 수 없는 일에 "최근에 로그인했는지"를 확인하는 데 쓴다.
	 */
	public String createAccessToken(UserAuthInfo user, Instant authTime) {
		Instant now = Instant.now();
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("sub", user.userId().toString());
		payload.put("email", user.email());
		payload.put("nickname", user.nickname());
		payload.put("role", user.role());
		payload.put("ver", user.tokenVersion());
		payload.put("iat", now.getEpochSecond());
		payload.put("exp", now.plusSeconds(accessTokenSeconds).getEpochSecond());
		if (authTime != null) {
			payload.put("auth_time", authTime.getEpochSecond());
		}
		return createToken(payload);
	}

	public AuthUser parseAccessToken(String token) {
		Map<String, Object> payload = parsePayload(token);
		long expiresAt = number(payload.get("exp"));
		if (Instant.now().getEpochSecond() >= expiresAt) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.");
		}

		return new AuthUser(
			Long.valueOf(payload.get("sub").toString()),
			payload.get("email").toString(),
			payload.get("nickname").toString(),
			payload.get("role").toString(),
			// 버전을 넣기 전에 발급한 토큰은 0번으로 본다. 컬럼 기본값과 같아 배포 직후에도 로그인이 풀리지 않는다.
			payload.containsKey("ver") ? (int) number(payload.get("ver")) : 0,
			// 이 값을 넣기 전에 발급한 토큰은 로그인 시각을 모른다. 그런 토큰은 최근 로그인이 필요한 일에 쓰지 못한다.
			payload.containsKey("auth_time") ? Instant.ofEpochSecond(number(payload.get("auth_time"))) : null
		);
	}

	public List<SimpleGrantedAuthority> authorities(AuthUser authUser) {
		return List.of(new SimpleGrantedAuthority("ROLE_" + authUser.role()));
	}

	private String createToken(Map<String, Object> payload) {
		try {
			String header = encodeJson(Map.of("alg", "HS256", "typ", "JWT"));
			String body = encodeJson(payload);
			String unsignedToken = header + "." + body;
			return unsignedToken + "." + sign(unsignedToken);
		} catch (Exception exception) {
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "failed to create access token", exception);
		}
	}

	private Map<String, Object> parsePayload(String token) {
		try {
			String[] parts = token.split("\\.");
			if (parts.length != 3) {
				throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다. 다시 로그인해 주세요.");
			}

			String unsignedToken = parts[0] + "." + parts[1];
			String expectedSignature = sign(unsignedToken);
			if (!constantTimeEquals(expectedSignature, parts[2])) {
				throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다. 다시 로그인해 주세요.");
			}

			String json = new String(BASE64_URL_DECODER.decode(parts[1]), StandardCharsets.UTF_8);
			return objectMapper.readValue(json, MAP_TYPE);
		} catch (ResponseStatusException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다. 다시 로그인해 주세요.", exception);
		}
	}

	private String encodeJson(Map<String, Object> value) throws Exception {
		return BASE64_URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(value));
	}

	private String sign(String value) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret, "HmacSHA256"));
		return BASE64_URL_ENCODER.encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
	}

	private boolean constantTimeEquals(String left, String right) {
		return MessageDigestSupport.constantTimeEquals(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
	}

	private long number(Object value) {
		if (value instanceof Number number) {
			return number.longValue();
		}
		return Long.parseLong(value.toString());
	}

	private static class MessageDigestSupport {
		static boolean constantTimeEquals(byte[] left, byte[] right) {
			if (left.length != right.length) {
				return false;
			}
			int result = 0;
			for (int i = 0; i < left.length; i++) {
				result |= left[i] ^ right[i];
			}
			return result == 0;
		}
	}
}
