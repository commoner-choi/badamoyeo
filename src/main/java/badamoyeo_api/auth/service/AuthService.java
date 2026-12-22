package badamoyeo_api.auth.service;

import java.util.UUID;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.regex.Pattern;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.common.Sha256;
import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.AuthUserResponse;
import badamoyeo_api.auth.dto.LoginRequest;
import badamoyeo_api.auth.dto.OAuthUserInfo;
import badamoyeo_api.auth.dto.RefreshTokenRecord;
import badamoyeo_api.auth.dto.SignupRequest;
import badamoyeo_api.auth.dto.UserAuthInfo;
import badamoyeo_api.auth.mapper.AuthMapper;
import badamoyeo_api.auth.security.JwtTokenProvider;

@Service
public class AuthService {
	public static final int MAX_NICKNAME_LENGTH = 40;
	private static final int MAX_EMAIL_LENGTH = 255;
	private static final int MAX_PASSWORD_BYTES = 72;
	/**
	 * 브라우저의 이메일 입력칸(HTML 표준)이 받는 글자만 받는다. users.email 의 정렬 규칙은 악센트를 무시해 vicţim@… 과 victim@… 을
	 * 같은 계정으로 보지만, 메일 서버에는 서로 다른 주소다. 꺾쇠를 받으면 a<victim@x.com> 이 메일에서는 victim@x.com 이 되어,
	 * 앞 글자만 바꿔 가며 이메일마다 세는 한도를 피해 한 사람에게 메일을 보낼 수 있다.
	 */
	private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+");
	private static final SecureRandom secureRandom = new SecureRandom();
	/** 같은 쿠키를 쓰는 여러 탭이 거의 동시에 갱신해도 내보내지 않는 시간. */
	static final Duration ROTATION_GRACE = Duration.ofSeconds(30);
	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final AuthMapper authMapper;
	private final PasswordEncoder passwordEncoder;
	private final JwtTokenProvider jwtTokenProvider;
	private final PasswordVerifier passwordVerifier;
	private final EmailCodeService emailCodeService;
	private final EmailCodeThrottle emailCodeThrottle;
	private final AuthMailSender authMailSender;
	private final TransactionTemplate transactionTemplate;
	private final long refreshTokenDays;

	public AuthService(
		AuthMapper authMapper,
		PasswordEncoder passwordEncoder,
		JwtTokenProvider jwtTokenProvider,
		PasswordVerifier passwordVerifier,
		EmailCodeService emailCodeService,
		EmailCodeThrottle emailCodeThrottle,
		AuthMailSender authMailSender,
		TransactionTemplate transactionTemplate,
		@Value("${auth.jwt.refresh-token-days}") long refreshTokenDays
	) {
		this.authMapper = authMapper;
		this.passwordEncoder = passwordEncoder;
		this.jwtTokenProvider = jwtTokenProvider;
		this.passwordVerifier = passwordVerifier;
		this.emailCodeService = emailCodeService;
		this.emailCodeThrottle = emailCodeThrottle;
		this.authMailSender = authMailSender;
		this.transactionTemplate = transactionTemplate;
		this.refreshTokenDays = refreshTokenDays;
	}

	/**
	 * 가입 인증번호를 메일로 보낸다. 이미 가입한 이메일이면 409 다(가입 화면은 원래 이를 알려 준다).
	 * 409 도 IP 한도에서 센다. 세지 않으면 주소 목록을 넣어 가입한 이메일을 얼마든지 골라낼 수 있다.
	 * 격리 수준을 낮추는 이유는 EmailCodeService.issue 에 있다.
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void requestSignupCode(String email, String clientIp) {
		String normalizedEmail = validEmail(email);
		if (authMapper.existsByEmail(normalizedEmail)) {
			emailCodeThrottle.checkIp(clientIp);
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다.");
		}
		emailCodeThrottle.check(EmailCodePurpose.SIGNUP, normalizedEmail, clientIp);
		authMailSender.sendSignupCode(normalizedEmail, emailCodeService.issue(EmailCodePurpose.SIGNUP, normalizedEmail));
	}

	/**
	 * 이메일로 받은 인증번호가 맞아야 가입된다. 남의 이메일로 먼저 가입해 진짜 주인을 막지 못하게 한다.
	 * 입력값과 중복을 먼저 확인해, 닉네임이 겹친 정도로 인증번호를 쓰지 않게 한다.
	 * 인증번호 비교는 트랜잭션 밖에서 하고(EmailCodeService.verify), 번호 사용·회원 저장·토큰 발급만 한 트랜잭션으로 묶는다.
	 */
	public AuthResponse signup(SignupRequest request) {
		validateSignup(request);
		SignupRequest normalizedRequest = normalizeSignupRequest(request);
		if (authMapper.existsByEmail(normalizedRequest.email())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다.");
		}
		if (authMapper.existsByNickname(normalizedRequest.nickname())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");
		}
		Long codeId = emailCodeService.verify(EmailCodePurpose.SIGNUP, normalizedRequest.email(), request.verificationCode());
		String encodedPassword = passwordEncoder.encode(normalizedRequest.password());

		return transactionTemplate.execute(status -> {
			emailCodeService.consume(codeId);
			authMapper.insertLocalUser(normalizedRequest, encodedPassword);
			return issueTokens(authMapper.findByEmail(normalizedRequest.email()));
		});
	}

	/**
	 * 트랜잭션으로 묶지 않는다. 시도 횟수는 PasswordVerifier 가 따로 커밋하고, 남는 쓰기는 토큰 저장 한 줄뿐이다.
	 * 묶으면 요청 하나가 커넥션을 두 개 쥐어, 풀 크기만큼 동시에 로그인할 때 서로를 기다리며 멈춘다.
	 */
	public AuthResponse login(LoginRequest request) {
		if (request == null || isBlank(request.email()) || isBlank(request.password())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이메일과 비밀번호를 입력해 주세요.");
		}

		LoginRequest normalizedRequest = normalizeLoginRequest(request);
		UserAuthInfo user = authMapper.findByEmail(normalizedRequest.email());
		if (user == null || !"ACTIVE".equals(user.status())) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
		}
		if (!"LOCAL".equals(user.provider()) || user.password() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "소셜 로그인으로 가입한 계정입니다. 소셜 로그인을 이용해 주세요.");
		}
		passwordVerifier.verify(user.userId(), normalizedRequest.password(), user.password(),
			warning -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다." + warning));

		return issueTokens(user);
	}

	/**
	 * 로그인 유지 토큰으로 액세스 토큰을 새로 받는다. 받을 때마다 로그인 유지 토큰도 새것으로 바꾼다(회전).
	 * - 이미 바꾼 토큰이 ROTATION_GRACE 안에 다시 오면 다른 탭이 같은 쿠키로 동시에 갱신한 것으로 보고 액세스 토큰만 준다.
	 *   새 쿠키는 먼저 바꾼 탭의 응답이 브라우저에 넣는다(쿠키는 탭끼리 같이 쓴다).
	 * - 그보다 늦게 오면 누군가 예전 토큰을 복사해 쓰는 것이다(재사용). 그 로그인(가족)을 모두 끊고 토큰 버전을 올려
	 *   이미 준 액세스 토큰도 막는다. 끊은 것이 롤백되지 않게 RefreshTokenReusedException 은 되돌리지 않는다.
	 * 만료일과 로그인 시각은 처음 로그인을 따른다. 갱신으로 만료일을 늘리면 쓰는 한 영원히 로그인된다.
	 */
	@Transactional(noRollbackFor = RefreshTokenReusedException.class)
	public AuthResponse refresh(String refreshTokenValue) {
		if (isBlank(refreshTokenValue)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "로그인이 필요합니다.");
		}

		LocalDateTime now = LocalDateTime.now();
		// 비밀번호 변경처럼 사용자를 먼저, 토큰을 나중에 잠근다. 거꾸로 잠그면 두 요청이 겹칠 때 데드락이 난다.
		UserAuthInfo user = authMapper.findRefreshTokenOwnerForUpdate(hash(refreshTokenValue));
		RefreshTokenRecord refreshToken = user == null ? null : authMapper.findRefreshTokenForUpdate(hash(refreshTokenValue));
		if (refreshToken == null || Boolean.TRUE.equals(refreshToken.revoked()) || !refreshToken.expiresAt().isAfter(now)) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.");
		}

		if (!"ACTIVE".equals(user.status())) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.");
		}

		Instant loggedInAt = refreshToken.authenticatedAt().atZone(ZoneId.systemDefault()).toInstant();
		if (refreshToken.rotatedAt() != null) {
			if (refreshToken.rotatedAt().isAfter(now.minus(ROTATION_GRACE))) {
				return new AuthResponse(jwtTokenProvider.createAccessToken(user, loggedInAt), null, toUserResponse(user));
			}
			authMapper.revokeRefreshTokenFamily(refreshToken.familyId());
			authMapper.increaseTokenVersion(refreshToken.userId());
			log.warn("Refresh token reuse detected. userId={}, familyId={}", refreshToken.userId(), refreshToken.familyId());
			throw new RefreshTokenReusedException();
		}

		authMapper.markRefreshTokenRotated(refreshToken.id(), now);
		String nextRefreshToken = createRefreshToken();
		saveRefreshToken(user, nextRefreshToken, refreshToken.familyId(),
			refreshToken.authenticatedAt(), now, refreshToken.expiresAt());
		return new AuthResponse(jwtTokenProvider.createAccessToken(user, loggedInAt), nextRefreshToken, toUserResponse(user));
	}

	/** 이 로그인에서 이어진 토큰(예전에 바꾼 것 포함)을 모두 끊는다. 예전 토큰이 남으면 로그아웃 뒤에도 재사용 경보가 울린다. */
	@Transactional
	public void logout(String refreshToken) {
		if (isBlank(refreshToken)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "로그인이 필요합니다.");
		}
		String familyId = authMapper.findRefreshTokenFamily(hash(refreshToken));
		if (familyId != null) {
			authMapper.revokeRefreshTokenFamily(familyId);
		}
	}

	/**
	 * 이 사용자의 모든 기기에서 로그인을 끊고, 요청한 기기에만 새 토큰을 준다.
	 * 리프레시 토큰을 무효로 만들고, 토큰 버전을 올려 이미 발급한 액세스 토큰도 바로 막는다.
	 */
	@Transactional
	public AuthResponse revokeAllAndIssueTokens(Long userId) {
		authMapper.revokeRefreshTokensOf(userId);
		authMapper.increaseTokenVersion(userId);
		return issueTokens(authMapper.findById(userId));
	}

	@Transactional
	public AuthResponse oauthLogin(OAuthUserInfo oauthUser) {
		if (oauthUser == null || isBlank(oauthUser.provider()) || isBlank(oauthUser.providerId())
			|| isBlank(oauthUser.email())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "oauth user info is required");
		}

		UserAuthInfo user = authMapper.findByProvider(oauthUser.provider(), oauthUser.providerId());
		if (user != null) {
			if (!"ACTIVE".equals(user.status())) {
				throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "사용할 수 없는 계정입니다.");
			}
			return issueTokens(user);
		}

		UserAuthInfo emailUser = authMapper.findByEmail(oauthUser.email());
		if (emailUser != null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 로그인 방법으로 이미 가입된 이메일입니다.");
		}

		String nickname = uniqueNickname(oauthUser.nickname(), oauthUser.email());
		authMapper.insertOAuthUser(oauthUser, nickname);
		UserAuthInfo createdUser = authMapper.findByProvider(oauthUser.provider(), oauthUser.providerId());
		return issueTokens(createdUser);
	}

	private AuthResponse issueTokens(UserAuthInfo user) {
		LocalDateTime now = LocalDateTime.now();
		String accessToken = jwtTokenProvider.createAccessToken(user, now.atZone(ZoneId.systemDefault()).toInstant());
		String refreshToken = createRefreshToken();
		saveRefreshToken(user, refreshToken, UUID.randomUUID().toString(), now, now, now.plusDays(refreshTokenDays));
		return new AuthResponse(accessToken, refreshToken, toUserResponse(user));
	}

	/**
	 * 비밀번호를 확인한 뒤 토큰을 넣기 전에 비밀번호가 바뀌면 넣지 않는다.
	 * 전에는 이때 옛 비밀번호로 만든 로그인이 "모든 기기에서 로그아웃" 뒤에도 남았다.
	 */
	private void saveRefreshToken(UserAuthInfo user, String refreshToken, String familyId, LocalDateTime authenticatedAt,
		LocalDateTime createdAt, LocalDateTime expiresAt) {
		if (authMapper.insertRefreshToken(user, hash(refreshToken), familyId, authenticatedAt, createdAt, expiresAt) == 0) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 바뀌었습니다. 다시 로그인해 주세요.");
		}
	}

	private AuthUserResponse toUserResponse(UserAuthInfo user) {
		return new AuthUserResponse(user.userId(), user.email(), user.nickname(), user.profileImageUrl());
	}

	/**
	 * 로그인 유지 토큰은 DB 에 SHA-256(hex) 로만 둔다. 토큰이 48바이트 난수라 추측할 수 없으므로
	 * 비밀번호처럼 느린 해시(BCrypt)는 필요 없고, 같은 입력이면 같은 값이라 WHERE 로 바로 찾을 수 있다.
	 */
	static String hash(String refreshToken) {
		return Sha256.hex(refreshToken);
	}

	private String createRefreshToken() {
		byte[] bytes = new byte[48];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private void validateSignup(SignupRequest request) {
		if (request == null || isBlank(request.email()) || isBlank(request.password()) || isBlank(request.nickname())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이메일, 비밀번호, 닉네임을 모두 입력해 주세요.");
		}
		validEmail(request.email());
		if (request.nickname().trim().length() > MAX_NICKNAME_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "닉네임은 " + MAX_NICKNAME_LENGTH + "자 이하여야 합니다.");
		}
		validateNewPassword(request.password());
	}

	/** 앞뒤 공백을 없앤 이메일. 비었거나 형식이 틀리면 400 이다. */
	public static String validEmail(String email) {
		String trimmed = email == null ? "" : email.trim();
		if (trimmed.isEmpty() || trimmed.length() > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matcher(trimmed).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "올바른 이메일을 입력해 주세요.");
		}
		return trimmed;
	}

	/** 가입과 비밀번호 변경이 같은 규칙을 쓴다. BCrypt 는 72바이트를 넘으면 예외를 던져 500 이 났다. */
	public static void validateNewPassword(String password) {
		if (password.length() < 8) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호는 8자 이상이어야 합니다.");
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호가 너무 깁니다. 영문 72자, 한글 24자 이하로 입력해 주세요.");
		}
	}

	private SignupRequest normalizeSignupRequest(SignupRequest request) {
		return new SignupRequest(request.email().trim(), request.password(), request.nickname().trim(), request.verificationCode());
	}

	private LoginRequest normalizeLoginRequest(LoginRequest request) {
		return new LoginRequest(request.email().trim(), request.password());
	}

	private String uniqueNickname(String nickname, String email) {
		String emailName = email.contains("@") ? email.substring(0, email.indexOf("@")) : email;
		String base = sanitizeNickname(isBlank(nickname) ? emailName : nickname);
		if (base.isBlank()) {
			base = "user";
		}
		if (!authMapper.existsByNickname(base)) {
			return base;
		}
		for (int sequence = 1; sequence <= 1000; sequence++) {
			String candidate = base + sequence;
			if (!authMapper.existsByNickname(candidate)) {
				return candidate;
			}
		}
		throw new ResponseStatusException(HttpStatus.CONFLICT, "닉네임을 만들지 못했습니다. 다시 시도해 주세요.");
	}

	private String sanitizeNickname(String value) {
		String sanitized = value == null ? "" : value.replaceAll("[^0-9A-Za-z가-힣_-]", "");
		if (sanitized.length() > MAX_NICKNAME_LENGTH) {
			return sanitized.substring(0, MAX_NICKNAME_LENGTH);
		}
		return sanitized;
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
