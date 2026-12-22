package badamoyeo_api.upload.config;

import java.time.Duration;
import java.util.concurrent.Semaphore;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import badamoyeo_api.upload.service.ImageSanitizer;

@Configuration
public class UploadConfig {
	/**
	 * 긴 변 2048px: 휴대폰 화면 폭의 두 배 정도라 크게 봐도 흐리지 않다.
	 * 4천만 화소: 휴대폰 사진(1,200만~5,000만 화소)은 대부분 받는다. WebP 는 메모리를 훨씬 많이 써 2048x2048 까지만 받는다.
	 * 동시에 2장: 한 장을 푸는 데 힙이 보통 64MB 안쪽, 큰 PNG 나 WebP 는 128~256MB 필요하다(docs/posts-and-uploads.md 에 잰 값).
	 * 몰려도 사진 처리가 쓰는 메모리를 묶어 둔다.
	 */
	@Bean
	ImageSanitizer imageSanitizer(
		@Value("${app.upload.image.max-edge:2048}") int maxEdge,
		@Value("${app.upload.image.max-pixels:40000000}") long maxPixels,
		@Value("${app.upload.image.max-webp-pixels:4200000}") long maxWebpPixels,
		@Value("${app.upload.image.concurrent-decodes:2}") int concurrentDecodes
	) {
		return new ImageSanitizer(maxEdge, maxPixels, maxWebpPixels, new Semaphore(concurrentDecodes), Duration.ofSeconds(10));
	}
}
