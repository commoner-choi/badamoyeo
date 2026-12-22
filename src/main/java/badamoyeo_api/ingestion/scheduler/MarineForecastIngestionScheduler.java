package badamoyeo_api.ingestion.scheduler;

import java.time.LocalDate;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import badamoyeo_api.ingestion.service.MarineForecastIngestionJob;

@Component
public class MarineForecastIngestionScheduler {
	private static final Logger log = LoggerFactory.getLogger(MarineForecastIngestionScheduler.class);

	private final MarineForecastIngestionJob ingestionJob;
	private final boolean enabled;
	private final boolean runOnStartup;

	public MarineForecastIngestionScheduler(
		MarineForecastIngestionJob ingestionJob,
		@Value("${openapi.marine.ingestion.enabled:false}") boolean enabled,
		@Value("${openapi.marine.ingestion.run-on-startup:false}") boolean runOnStartup
	) {
		this.ingestionJob = ingestionJob;
		this.enabled = enabled;
		this.runOnStartup = runOnStartup;
	}

	/**
	 * 수집은 별도 스레드에서 한다. 스프링은 이 이벤트를 듣는 메서드가 모두 끝나야 요청을 받을 준비가 됐다고 알린다
	 * (readiness). 여기서 기다리면 공공 API 가 느린 동안 서버가 떠 있는데도 503 으로 보인다.
	 * 데몬 스레드라 수집 중이어도 서버 종료를 막지 않는다. 블록마다 트랜잭션이 따로라 반쯤 저장된 블록은 남지 않는다.
	 */
	@EventListener(ApplicationReadyEvent.class)
	public void ingestOnStartup() {
		if (!runOnStartup) {
			return;
		}
		Thread.ofPlatform().name("marine-ingestion-startup").daemon(true).start(() -> ingestLatestForecasts("startup"));
	}

	@Scheduled(cron = "${openapi.marine.ingestion.cron:0 10 3,9,15,21 * * *}", zone = "Asia/Seoul")
	public void ingestLatestForecasts() {
		ingestLatestForecasts("schedule");
	}

	private void ingestLatestForecasts(String trigger) {
		if (!enabled) {
			return;
		}
		try {
			log.info("Start marine forecast ingestion. trigger={}", trigger);
			if (ingestionJob.run(LocalDate.now())) {
				log.info("Finish marine forecast ingestion. trigger={}", trigger);
			} else {
				log.info("Skip marine forecast ingestion because another ingestion is already running. trigger={}", trigger);
			}
		} catch (ResponseStatusException exception) {
			log.warn("Skip marine forecast ingestion. trigger={}, status={}, reason={}",
				trigger,
				exception.getStatusCode(),
				exception.getReason());
		} catch (Exception exception) {
			log.error("Failed marine forecast ingestion. trigger={}", trigger, exception);
		}
	}
}
