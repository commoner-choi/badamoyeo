package badamoyeo_api.mail;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/** SMTP 로 보낸다(spring.mail.*). 제목과 본문이 한글이라 UTF-8 로 만든다. */
@Component
public class SmtpMailDelivery implements MailDelivery {
	private static final String SENDER_NAME = "바다모여";

	private final JavaMailSender mailSender;
	private final String from;

	public SmtpMailDelivery(JavaMailSender mailSender, @Value("${app.mail.from}") String from) {
		this.mailSender = mailSender;
		this.from = from;
	}

	@Override
	public void send(String to, String subject, String body) {
		MimeMessage message = mailSender.createMimeMessage();
		try {
			MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
			helper.setFrom(from, SENDER_NAME);
			helper.setTo(to);
			helper.setSubject(subject);
			helper.setText(body, false);
		} catch (MessagingException | UnsupportedEncodingException exception) {
			throw new IllegalStateException("메일을 만들지 못했습니다.", exception);
		}
		mailSender.send(message);
	}
}
