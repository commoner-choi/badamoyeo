package badamoyeo_api.auth.service;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import badamoyeo_api.auth.mapper.EmailCodeMapper;

/** 쓰였거나 만료된 인증번호는 다시 쓸 수 없고 이메일 주소가 남으므로 매일 지운다. */
@Component
public class EmailCodeSweeper {
	private static final Logger log = LoggerFactory.getLogger(EmailCodeSweeper.class);
	private static final int BATCH = 1000;

	private final EmailCodeMapper emailCodeMapper;

	public EmailCodeSweeper(EmailCodeMapper emailCodeMapper) {
		this.emailCodeMapper = emailCodeMapper;
	}

	@Scheduled(cron = "${app.auth.email-code-sweep-cron:0 50 4 * * *}", zone = "Asia/Seoul")
	public void sweep() {
		LocalDateTime now = LocalDateTime.now();
		int total = 0;
		int deleted;
		do {
			deleted = emailCodeMapper.deleteFinished(now, BATCH);
			total += deleted;
		} while (deleted == BATCH);
		log.info("Swept finished email codes. deleted={}", total);
	}
}
