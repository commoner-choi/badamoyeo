package badamoyeo_api.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import badamoyeo_api.common.RequestRateLimiter;
import badamoyeo_api.common.TooManyRequestsException;

/**
 * 인증번호 메일 요청 한도. 막지 않으면 남의 이메일 주소로 메일을 퍼붓거나, 메일 서비스의 발송 한도를 다 쓸 수 있다.
 * 이메일마다 1분에 1번과 1시간에 per-email-hourly 번, IP 마다 1시간에 per-ip-hourly 번.
 * a+1@…, a+2@… 는 같은 메일함으로 가는 곳이 많아 + 뒤를 떼고 센다.
 * 가입 여부와 상관없이 같은 한도를 적용해 응답으로 가입 여부가 드러나지 않게 한다.
 */
@Component
public class EmailCodeThrottle {
	private final RequestRateLimiter perEmailCooldown;
	private final RequestRateLimiter perEmailHourly;
	private final RequestRateLimiter perIpHourly;

	public EmailCodeThrottle(
		@Value("${app.auth.email-code.per-email-hourly:5}") int perEmailHourly,
		@Value("${app.auth.email-code.per-ip-hourly:30}") int perIpHourly
	) {
		Clock clock = Clock.systemUTC();
		this.perEmailCooldown = new RequestRateLimiter(1, Duration.ofMinutes(1), clock);
		this.perEmailHourly = new RequestRateLimiter(perEmailHourly, Duration.ofHours(1), clock);
		this.perIpHourly = new RequestRateLimiter(perIpHourly, Duration.ofHours(1), clock);
	}

	/** 짧은 한도부터 본다. 버튼을 연달아 누른 요청이 1시간 한도를 깎지 않게 하기 위해서다. */
	public void check(EmailCodePurpose purpose, String email, String clientIp) {
		String emailKey = purpose + ":" + email.toLowerCase(Locale.ROOT).replaceFirst("\\+[^@]*@", "@");
		perEmailCooldown.tryAcquire(emailKey).ifPresent(retryAfter -> {
			throw new TooManyRequestsException("인증번호는 1분에 한 번 받을 수 있습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
		});
		perEmailHourly.tryAcquire(emailKey).ifPresent(retryAfter -> {
			throw new TooManyRequestsException("인증번호를 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
		});
		checkIp(clientIp);
	}

	public void checkIp(String clientIp) {
		perIpHourly.tryAcquire(clientIp).ifPresent(retryAfter -> {
			throw new TooManyRequestsException("인증번호를 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
		});
	}

	@Scheduled(fixedDelayString = "PT10M")
	public void evictIdle() {
		perEmailCooldown.evictIdle();
		perEmailHourly.evictIdle();
		perIpHourly.evictIdle();
	}
}
