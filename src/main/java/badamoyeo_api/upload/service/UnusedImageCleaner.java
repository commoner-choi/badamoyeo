package badamoyeo_api.upload.service;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import badamoyeo_api.upload.mapper.ImageUsageMapper;

/**
 * 더 이상 어디에도 쓰이지 않는 업로드 파일을 지운다. /uploads 는 로그인 없이 열려 있어 남겨 두면 누구나 받는다.
 * 파일은 되돌릴 수 없으므로 DB 변경이 확정된 뒤에 지운다. 쓰이는지는 호출한 트랜잭션 안에서 보므로
 * 방금 지운 행은 이미 빠져 있다.
 */
@Component
public class UnusedImageCleaner {
	private final ImageUsageMapper imageUsageMapper;
	private final FileStorageService fileStorageService;

	public UnusedImageCleaner(ImageUsageMapper imageUsageMapper, FileStorageService fileStorageService) {
		this.imageUsageMapper = imageUsageMapper;
		this.fileStorageService = fileStorageService;
	}

	public void deleteAfterCommit(Collection<String> imageUrls) {
		List<String> unusedPaths = imageUrls.stream()
			.filter(Objects::nonNull)
			.map(fileStorageService::storedPath)
			.flatMap(Optional::stream)
			.distinct()
			.filter(path -> !imageUsageMapper.isImageInUse(path))
			.toList();
		if (unusedPaths.isEmpty()) {
			return;
		}
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			unusedPaths.forEach(fileStorageService::delete);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				unusedPaths.forEach(fileStorageService::delete);
			}
		});
	}
}
