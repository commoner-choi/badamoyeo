package badamoyeo_api.mail;

/** 메일 한 통을 보낸다. 실패하면 예외를 던진다. 테스트에서는 보내지 않고 모아 두는 구현으로 바꾼다. */
public interface MailDelivery {
	void send(String to, String subject, String body);
}
