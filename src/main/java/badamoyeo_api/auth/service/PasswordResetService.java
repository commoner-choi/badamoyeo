package badamoyeo_api.auth.service;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.PasswordResetRequest;
import badamoyeo_api.auth.dto.UserAuthInfo;
import badamoyeo_api.auth.mapper.AuthMapper;

/**
 * 비밀번호 찾기. 이메일로 받은 인증번호와 새 비밀번호를 보내면 바꾸고 바로 로그인시킨다.
 * 가입했는지는 응답으로 드러내지 않는다(같은 응답, 같은 한도, 메일은 따로 보내 응답 시간도 같다).
 */
@Service
public class PasswordResetService {
	private static final Map<String, String> PROVIDER_LABELS = Map.of("GOOGLE", "Google", "KAKAO", "카카오", "NAVER", "네이버");
	private static final String INVALID = "인증번호가 올바르지 않거나 만료되었습니다. 인증번호를 다시 받아 주세요.";

	private final AuthMapper authMapper;
	private final PasswordEncoder passwordEncoder;
	private final AuthService authService;
	private final EmailCodeService emailCodeService;
	private final EmailCodeThrottle emailCodeThrottle;
	private final AuthMailSender authMailSender;
	private final TransactionTemplate transactionTemplate;

	public PasswordResetService(AuthMapper authMapper, PasswordEncoder passwordEncoder, AuthService authService,
		EmailCodeService emailCodeService, EmailCodeThrottle emailCodeThrottle, AuthMailSender authMailSender,
		TransactionTemplate transactionTemplate) {
		this.authMapper = authMapper;
		this.passwordEncoder = passwordEncoder;
		this.authService = authService;
		this.emailCodeService = emailCodeService;
		this.emailCodeThrottle = emailCodeThrottle;
		this.authMailSender = authMailSender;
		this.transactionTemplate = transactionTemplate;
	}

	/**
	 * 이메일 계정이면 인증번호를, 소셜 계정이면 소셜 로그인 안내를 보낸다. 가입하지 않은 이메일에는 보내지 않는다.
	 * 번호는 메일을 보내지 않는 경우에도 만들어 둔다. 없으면 틀린 번호를 넣었을 때 "4번 더 틀리면"이 나오는지로 가입 여부를 안다.
	 * 한도는 가입 여부를 보기 전에 확인해 모든 이메일에 똑같이 적용한다.
	 * 메일은 입력한 이메일이 아니라 찾은 계정의 이메일로 보낸다. DB 가 같다고 본 두 주소가 메일 서버에서는 다른 사람일 수 있다.
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void requestCode(String email, String clientIp) {
		String normalizedEmail = AuthService.validEmail(email);
		emailCodeThrottle.check(EmailCodePurpose.PASSWORD_RESET, normalizedEmail, clientIp);
		UserAuthInfo user = authMapper.findByEmail(normalizedEmail);
		String code = emailCodeService.issue(EmailCodePurpose.PASSWORD_RESET, user == null ? normalizedEmail : user.email());
		if (user == null || !"ACTIVE".equals(user.status())) {
			return;
		}
		if (!"LOCAL".equals(user.provider())) {
			authMailSender.sendSocialAccountNotice(user.email(), PROVIDER_LABELS.getOrDefault(user.provider(), user.provider()));
			return;
		}
		authMailSender.sendPasswordResetCode(user.email(), code);
	}

	/**
	 * 새 비밀번호를 넣고, 다른 기기의 로그인을 모두 끊은 뒤 이 기기에만 새 토큰을 준다.
	 * 비밀번호를 잊은 사람만이 아니라 비밀번호를 도둑맞은 사람도 쓰므로, 훔친 사람의 로그인을 끊어야 한다.
	 * 인증번호 비교는 트랜잭션 밖에서 하고(EmailCodeService.verify), 번호 사용·비밀번호 변경·토큰 발급만 한 트랜잭션으로 묶는다.
	 */
	public AuthResponse reset(PasswordResetRequest request) {
		if (request == null || request.newPassword() == null || request.newPassword().isBlank()
			|| request.newPasswordConfirm() == null || request.newPasswordConfirm().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 비밀번호를 입력해 주세요.");
		}
		String email = AuthService.validEmail(request.email());
		if (!request.newPassword().equals(request.newPasswordConfirm())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 비밀번호가 서로 다릅니다.");
		}
		AuthService.validateNewPassword(request.newPassword());
		Long codeId = emailCodeService.verify(EmailCodePurpose.PASSWORD_RESET, email, request.verificationCode());
		String encodedPassword = passwordEncoder.encode(request.newPassword());

		return transactionTemplate.execute(status -> {
			emailCodeService.consume(codeId);
			UserAuthInfo user = authMapper.findByEmail(email);
			if (user == null || authMapper.resetPassword(user.userId(), encodedPassword) == 0) {
				// 번호를 받은 뒤 탈퇴했거나 소셜 계정이다. 가입 여부를 드러내지 않게 같은 문구를 쓴다.
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID);
			}
			return authService.revokeAllAndIssueTokens(user.userId());
		});
	}
}
