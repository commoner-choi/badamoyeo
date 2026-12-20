package badamoyeo_api.auth.service;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import badamoyeo_api.auth.mapper.AuthMapper;

/**
 * 로그인할 때마다 토큰이 한 줄씩 생기는데 지우는 곳이 없어 표가 계속 커졌다.
 * 하루에 한 번, 만료되었거나 끊긴 토큰을 지운다.
 */
@Component
public class RefreshTokenSweeper {
	private static final Logger log = LoggerFactory.getLogger(RefreshTokenSweeper.class);
	private static final int BATCH = 1000;

	private final AuthMapper authMapper;

	public RefreshTokenSweeper(AuthMapper authMapper) {
		this.authMapper = authMapper;
	}

	@Scheduled(cron = "${app.auth.refresh-token-sweep-cron:0 40 4 * * *}", zone = "Asia/Seoul")
	public void sweep() {
		LocalDateTime now = LocalDateTime.now();
		int total = 0;
		int deleted;
		do {
			deleted = authMapper.deleteFinishedRefreshTokens(now, BATCH);
			total += deleted;
		} while (deleted == BATCH);
		log.info("Swept finished refresh tokens. deleted={}", total);
	}
}
