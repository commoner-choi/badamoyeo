package badamoyeo_api.support;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import badamoyeo_api.mail.MailDelivery;

/** 테스트에서는 메일을 실제로 보내지 않고 받은 편지함에 모아 둔다. */
@TestConfiguration
public class TestMailbox {
	@Bean
	@Primary
	public Inbox inbox() {
		return new Inbox();
	}

	public record SentMail(String to, String subject, String body) {
	}

	public static class Inbox implements MailDelivery {
		private static final Pattern CODE = Pattern.compile("\\b(\\d{6})\\b");
		private final List<SentMail> sent = new CopyOnWriteArrayList<>();

		@Override
		public void send(String to, String subject, String body) {
			sent.add(new SentMail(to, subject, body));
		}

		public void clear() {
			sent.clear();
		}

		public List<SentMail> sentTo(String to) {
			return sent.stream().filter(mail -> mail.to().equalsIgnoreCase(to)).toList();
		}

		/** 메일은 커밋 뒤 따로 보내므로 잠시 기다린다. 가장 최근 메일을 돌려준다. */
		public SentMail awaitLatestTo(String to) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (System.nanoTime() < deadline) {
				List<SentMail> mails = sentTo(to);
				if (!mails.isEmpty()) {
					return mails.get(mails.size() - 1);
				}
				Thread.sleep(10);
			}
			throw new AssertionError(to + " 로 보낸 메일이 5초 안에 없습니다.");
		}

		public String awaitCodeTo(String to) throws InterruptedException {
			Matcher matcher = CODE.matcher(awaitLatestTo(to).body());
			if (!matcher.find()) {
				throw new AssertionError("메일에 6자리 인증번호가 없습니다.");
			}
			return matcher.group(1);
		}
	}
}
