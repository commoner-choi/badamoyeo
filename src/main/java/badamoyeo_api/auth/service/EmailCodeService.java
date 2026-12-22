package badamoyeo_api.auth.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.auth.dto.EmailCodeRow;
import badamoyeo_api.auth.mapper.EmailCodeMapper;
import badamoyeo_api.common.Sha256;

/**
 * 이메일로 보내는 6자리 인증번호. 가입과 비밀번호 찾기가 같이 쓴다.
 * 링크 대신 번호를 쓰는 이유: 번호는 요청한 화면(같은 브라우저)에 직접 넣어야 하므로, 남이 내 이메일로 보낸 요청의 메일을
 * 실수로 눌러 그 사람의 가입이나 비밀번호 변경을 완료해 주는 일이 없다.
 * 10분 뒤 만료, 5번 틀리면 무효, 한 번만 쓰고, 새로 받으면 예전 번호는 무효다. DB 에는 해시만 둔다.
 * 번호가 10^6 가지뿐이라 해시만으로는 숨기기 어렵지만, 10분 안에 만료되고 5번까지만 받으므로 온라인으로 맞히기는 어렵다.
 */
@Service
public class EmailCodeService {
	static final int MAX_ATTEMPTS = 5;
	private static final Duration TTL = Duration.ofMinutes(10);
	private static final String INVALID = "인증번호가 올바르지 않거나 만료되었습니다. 인증번호를 다시 받아 주세요.";
	private static final String TOO_MANY_WRONG = "인증번호를 %d번 틀렸습니다. 인증번호를 다시 받아 주세요.".formatted(MAX_ATTEMPTS);

	private final EmailCodeMapper emailCodeMapper;
	private final EmailCodeAttemptRecorder attemptRecorder;
	private final SecureRandom random = new SecureRandom();

	public EmailCodeService(EmailCodeMapper emailCodeMapper, EmailCodeAttemptRecorder attemptRecorder) {
		this.emailCodeMapper = emailCodeMapper;
		this.attemptRecorder = attemptRecorder;
	}

	/**
	 * 새 번호를 만들어 저장하고 원문을 돌려준다. 원문은 메일로만 보낸다.
	 * 부르는 트랜잭션은 READ COMMITTED 여야 한다. 기본값(REPEATABLE READ)에서는 무효로 만들 예전 번호가 없을 때 supersede 가
	 * 빈자리(갭)를 잠그고, 서로 다른 두 사람이 같은 빈자리에 번호를 넣으려다 데드락이 난다.
	 */
	public String issue(EmailCodePurpose purpose, String email) {
		String code = "%06d".formatted(random.nextInt(1_000_000));
		LocalDateTime now = LocalDateTime.now();
		emailCodeMapper.supersede(email, purpose.name(), now);
		emailCodeMapper.insert(email, purpose.name(), hash(purpose, email, code), now, now.plus(TTL));
		return code;
	}

	/**
	 * 번호가 맞는지 보고 그 번호의 id 를 돌려준다. 아직 쓴 것으로 표시하지 않으므로 이어서 consume 을 불러야 한다.
	 * 틀린 횟수는 새 트랜잭션으로 커밋한다. 바깥 트랜잭션 안에서 부르면 커넥션을 두 개 쥐므로 트랜잭션을 열기 전에 부른다.
	 */
	public Long verify(EmailCodePurpose purpose, String email, String code) {
		if (code == null || code.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이메일 인증번호를 입력해 주세요.");
		}
		LocalDateTime now = LocalDateTime.now();
		EmailCodeRow row = emailCodeMapper.findLatestUnused(email, purpose.name());
		if (row == null || !row.expiresAt().isAfter(now)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID);
		}
		boolean correct = sameHash(row.codeHash(), hash(purpose, email, code.trim()));
		EmailCodeAttemptRecorder.Attempt attempt = attemptRecorder.record(row.id(), correct, MAX_ATTEMPTS);
		String rejected = switch (attempt.result()) {
			case CORRECT -> null;
			case USED -> INVALID;
			case EXHAUSTED -> TOO_MANY_WRONG;
			case WRONG -> attempt.left() > 0
				? "인증번호가 올바르지 않습니다. %d번 더 틀리면 인증번호를 다시 받아야 합니다.".formatted(attempt.left())
				: TOO_MANY_WRONG;
		};
		if (rejected != null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, rejected);
		}
		return row.id();
	}

	/**
	 * 번호를 쓴 것으로 표시한다. 가입 같은 뒤 작업과 한 트랜잭션에서 불러, 뒤 작업이 실패하면 표시도 되돌려져 같은 번호로 다시 할 수 있게 한다.
	 * verify 와 사이에 다른 요청이 먼저 썼거나 새 번호를 받았으면 바뀌는 줄이 없어 거절한다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void consume(Long codeId) {
		if (emailCodeMapper.consume(codeId, LocalDateTime.now()) == 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID);
		}
	}

	/**
	 * 용도와 이메일을 함께 넣어 같은 번호라도 행마다 해시가 다르게 한다(번호 10^6 개의 해시표 하나로 모든 행을 풀지 못하게).
	 * 용도·이메일을 가르는 일은 WHERE 가 한다. 이메일은 대소문자를 가리지 않는다(DB 정렬 규칙과 같게).
	 */
	static String hash(EmailCodePurpose purpose, String email, String code) {
		return Sha256.hex(purpose.name() + ":" + email.toLowerCase(Locale.ROOT) + ":" + code);
	}

	private static boolean sameHash(String left, String right) {
		return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
	}
}
