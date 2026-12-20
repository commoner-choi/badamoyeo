package badamoyeo_api.upload.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FileStorageService {
	private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
	private static final Pattern CATEGORY_PATTERN = Pattern.compile("[a-zA-Z0-9_-]+");
	/** 이 서버가 저장한 파일 이름 모양이다. 업로드 폴더에 다른 파일이 있어도 건드리지 않는다. */
	private static final Pattern STORED_PATH = Pattern.compile("[a-zA-Z0-9_-]+/[0-9a-f-]{36}\\.[a-z]+");
	private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "webp");
	private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
		"image/jpeg",
		"image/png",
		"image/gif",
		"image/webp"
	);

	private final Path uploadDirectory;
	private final String publicUrlPrefix;
	private final Pattern storedUrlPattern;
	private final long maxFileSizeBytes;
	private final ImageSanitizer imageSanitizer;

	public FileStorageService(
		@Value("${app.upload.directory:uploads}") String uploadDirectory,
		@Value("${app.upload.public-url-prefix:/uploads}") String publicUrlPrefix,
		@Value("${app.upload.max-file-size-bytes:5242880}") long maxFileSizeBytes,
		ImageSanitizer imageSanitizer
	) {
		this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize();
		this.publicUrlPrefix = trimTrailingSlash(publicUrlPrefix);
		this.storedUrlPattern = Pattern.compile(
			Pattern.quote(this.publicUrlPrefix) + "/([a-zA-Z0-9_-]+/[0-9a-f-]{36}\\.[a-z]+)$"
		);
		this.maxFileSizeBytes = maxFileSizeBytes;
		this.imageSanitizer = imageSanitizer;
	}

	public List<String> storeImages(List<MultipartFile> files, String category) {
		if (files == null || files.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지를 선택해 주세요.");
		}
		return files.stream()
			.map(file -> storeImage(file, category))
			.toList();
	}

	/** 사진을 다시 그려(위치 정보 제거, 크기 제한) 저장한다. 확장자는 파일 이름이 아니라 내용으로 정한다. */
	public String storeImage(MultipartFile file, String category) {
		validate(file);
		String normalizedCategory = normalizeCategory(category);
		ImageSanitizer.CleanImage image;
		try {
			image = imageSanitizer.clean(file.getBytes());
		} catch (IOException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사진을 읽을 수 없습니다. 다시 올려 주세요.", exception);
		}
		String filename = UUID.randomUUID() + "." + image.extension();
		Path categoryDirectory = uploadDirectory.resolve(normalizedCategory).normalize();
		Path target = categoryDirectory.resolve(filename).normalize();
		if (!target.startsWith(uploadDirectory)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid upload path");
		}

		try {
			Files.createDirectories(categoryDirectory);
			Files.write(target, image.bytes());
		} catch (IOException exception) {
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "failed to store image", exception);
		}

		return publicUrlPrefix + "/" + normalizedCategory + "/" + filename;
	}

	/** 이 서버가 저장한 이미지 주소면 업로드 폴더 안의 경로를 돌려준다. 절대 주소도 받는다. */
	public Optional<String> storedPath(String imageUrl) {
		Matcher matcher = storedUrlPattern.matcher(imageUrl);
		return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
	}

	/**
	 * 이 서버가 category 로 저장한 사진이면 저장할 때 돌려준 주소(한 가지 모양)를 돌려준다.
	 * 화면이 절대 주소로 보내도 같은 사진은 같은 주소로 저장되고, 다른 사이트 주소나 다른 분류의 사진은 비어 있다.
	 */
	public Optional<String> ownUploadUrl(String imageUrl, String category) {
		if (imageUrl == null) {
			return Optional.empty();
		}
		return storedPath(imageUrl.trim())
			.filter(path -> path.startsWith(category + "/"))
			.map(path -> publicUrlPrefix + "/" + path);
	}

	/** 업로드 폴더의 파일 중 마지막으로 바뀐 때가 before 보다 이른 것의 저장 경로(분류/파일명)다. */
	public List<String> storedPathsOlderThan(Instant before) {
		if (!Files.isDirectory(uploadDirectory)) {
			return List.of();
		}
		try (Stream<Path> files = Files.walk(uploadDirectory, 2)) {
			return files
				.filter(Files::isRegularFile)
				.filter(file -> lastModified(file).isBefore(before))
				.map(file -> uploadDirectory.relativize(file).toString().replace('\\', '/'))
				.filter(path -> STORED_PATH.matcher(path).matches())
				.toList();
		} catch (IOException exception) {
			log.warn("Failed to list uploaded images. directory={}", uploadDirectory, exception);
			return List.of();
		}
	}

	private Instant lastModified(Path file) {
		try {
			return Files.getLastModifiedTime(file).toInstant();
		} catch (IOException exception) {
			return Instant.MAX;
		}
	}

	public void delete(String storedPath) {
		try {
			Files.deleteIfExists(uploadDirectory.resolve(storedPath));
		} catch (IOException exception) {
			log.warn("Failed to delete uploaded image. path={}", storedPath, exception);
		}
	}

	private void validate(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지를 선택해 주세요.");
		}
		if (file.getSize() > maxFileSizeBytes) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지 용량이 너무 큽니다.");
		}

		String extension = extension(file.getOriginalFilename());
		if (!ALLOWED_EXTENSIONS.contains(extension)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "jpg, png, gif, webp 이미지만 올릴 수 있습니다.");
		}

		String contentType = file.getContentType();
		contentType = contentType == null ? null : contentType.toLowerCase();
		if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "jpg, png, gif, webp 이미지만 올릴 수 있습니다.");
		}
	}

	private String normalizeCategory(String category) {
		if (category == null || !CATEGORY_PATTERN.matcher(category).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid upload category");
		}
		return category;
	}

	private String extension(String originalFilename) {
		if (originalFilename == null || !originalFilename.contains(".")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지 파일을 확인할 수 없습니다. jpg, png, gif, webp 파일을 올려 주세요.");
		}
		String extension = originalFilename.substring(originalFilename.lastIndexOf('.') + 1).toLowerCase();
		if (extension.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지 파일을 확인할 수 없습니다. jpg, png, gif, webp 파일을 올려 주세요.");
		}
		return extension;
	}

	private String trimTrailingSlash(String value) {
		if (value.endsWith("/")) {
			return value.substring(0, value.length() - 1);
		}
		return value;
	}
}
