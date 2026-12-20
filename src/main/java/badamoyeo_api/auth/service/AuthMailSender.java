package badamoyeo_api.auth.service;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import badamoyeo_api.mail.MailDelivery;
import jakarta.annotation.PreDestroy;

/**
 * 인증 메일을 DB 변경이 확정된 뒤에, 요청 스레드와 따로 보낸다.
 * - 커밋 뒤: 저장이 롤백됐는데 쓸 수 없는 번호가 메일로 가는 일이 없다.
 * - 따로: SMTP 가 느려도 응답이 늦지 않고, 가입한 이메일인지(메일을 보냈는지)가 응답 시간으로 드러나지 않는다.
 * 보내기에 실패하면 로그만 남긴다. 사용자는 1분 뒤 번호를 다시 받을 수 있다. 재시도 큐(아웃박스)는 두지 않았다.
 */
@Component
public class AuthMailSender {
	private static final Logger log = LoggerFactory.getLogger(AuthMailSender.class);

	private final MailDelivery mailDelivery;
	// SMTP 연결을 몇 개만 쓰도록 스레드 두 개로 제한한다.
	private final ExecutorService executor = Executors.newFixedThreadPool(2, new MailThreadFactory());

	public AuthMailSender(MailDelivery mailDelivery) {
		this.mailDelivery = mailDelivery;
	}

	public void sendSignupCode(String email, String code) {
		sendAfterCommit(email, "[바다모여] 가입 인증번호", """
			바다모여 가입 인증번호는 %s 입니다.
			10분 안에 가입 화면에 입력해 주세요.

			직접 요청하지 않았다면 이 메일은 무시해 주세요. 인증번호를 입력하지 않으면 가입되지 않습니다.
			""".formatted(code));
	}

	public void sendPasswordResetCode(String email, String code) {
		sendAfterCommit(email, "[바다모여] 비밀번호 재설정 인증번호", """
			비밀번호 재설정 인증번호는 %s 입니다.
			10분 안에 비밀번호 찾기 화면에 입력해 주세요.

			직접 요청하지 않았다면 이 메일은 무시해 주세요. 비밀번호는 바뀌지 않습니다.
			""".formatted(code));
	}

	public void sendSocialAccountNotice(String email, String providerLabel) {
		sendAfterCommit(email, "[바다모여] 비밀번호 찾기 안내", """
			이 이메일은 %1$s 로그인으로 가입한 계정이라 바다모여 비밀번호가 없습니다.
			로그인 화면에서 '%1$s로 계속하기'를 눌러 로그인해 주세요.

			직접 요청하지 않았다면 이 메일은 무시해 주세요.
			""".formatted(providerLabel));
	}

	private void sendAfterCommit(String to, String subject, String body) {
		Runnable send = () -> executor.execute(() -> {
			try {
				mailDelivery.send(to, subject, body);
			} catch (RuntimeException exception) {
				// 받는 주소는 개인정보라 남기지 않는다.
				log.warn("Failed to send auth mail. subject={}", subject, exception);
			}
		});
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			send.run();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				send.run();
			}
		});
	}

	@PreDestroy
	void shutdown() {
		executor.shutdown();
	}

	private static final class MailThreadFactory implements java.util.concurrent.ThreadFactory {
		private final AtomicInteger count = new AtomicInteger();

		@Override
		public Thread newThread(Runnable runnable) {
			Thread thread = new Thread(runnable, "auth-mail-" + count.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		}
	}
}
