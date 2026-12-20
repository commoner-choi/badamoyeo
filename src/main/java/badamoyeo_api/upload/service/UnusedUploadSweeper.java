package badamoyeo_api.upload.service;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import badamoyeo_api.upload.mapper.ImageUsageMapper;

/**
 * 사진은 글을 쓰기 전에 먼저 올린다. 글을 쓰다 그만두면 파일만 남고 어디서도 지우지 않았다.
 * 하루에 한 번, 올린 지 하루가 지났는데 글에도 프로필에도 쓰이지 않은 파일을 지운다.
 * 하루를 기다리는 것은 글쓰기 화면을 열어 둔 사람의 사진을 지우지 않기 위해서다.
 */
@Component
public class UnusedUploadSweeper {
	private static final Logger log = LoggerFactory.getLogger(UnusedUploadSweeper.class);
	private static final Duration GRACE = Duration.ofDays(1);

	private final FileStorageService fileStorageService;
	private final ImageUsageMapper imageUsageMapper;

	public UnusedUploadSweeper(FileStorageService fileStorageService, ImageUsageMapper imageUsageMapper) {
		this.fileStorageService = fileStorageService;
		this.imageUsageMapper = imageUsageMapper;
	}

	@Scheduled(cron = "${app.upload.sweep-cron:0 30 4 * * *}", zone = "Asia/Seoul")
	public void sweep() {
		int deleted = 0;
		for (String storedPath : fileStorageService.storedPathsOlderThan(Instant.now().minus(GRACE))) {
			if (!imageUsageMapper.isImageInUse(storedPath)) {
				fileStorageService.delete(storedPath);
				deleted++;
			}
		}
		log.info("Swept unused uploads. deleted={}", deleted);
	}
}
