package badamoyeo_api.upload.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Semaphore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.support.TestImages;

class FileStorageServiceTest {
	@TempDir
	Path uploadDirectory;

	private final ImageSanitizer sanitizer = new ImageSanitizer(2048, 40_000_000, 4_200_000, new Semaphore(2), Duration.ofSeconds(5));

	@Test
	void storesImageUnderCategoryDirectory() {
		FileStorageService service = new FileStorageService(uploadDirectory.toString(), "/uploads", 1024 * 1024, sanitizer);
		MockMultipartFile file = new MockMultipartFile(
			"image",
			"photo.PNG",
			"IMAGE/PNG",
			TestImages.png(8, 8)
		);

		String imageUrl = service.storeImage(file, "profiles");

		assertThat(imageUrl).startsWith("/uploads/profiles/");
		assertThat(Files.exists(uploadDirectory.resolve("profiles"))).isTrue();
	}

	@Test
	void 파일_이름이_아니라_내용으로_확장자를_정한다() {
		FileStorageService service = new FileStorageService(uploadDirectory.toString(), "/uploads", 1024 * 1024, sanitizer);
		MockMultipartFile jpegNamedPng = new MockMultipartFile("image", "photo.png", "image/png",
			TestImages.jpeg(TestImages.solid(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB)));

		assertThat(service.storeImage(jpegNamedPng, "posts")).endsWith(".jpg");
	}

	@Test
	void rejectsPathTraversalCategory() {
		FileStorageService service = new FileStorageService(uploadDirectory.toString(), "/uploads", 1024 * 1024, sanitizer);
		MockMultipartFile file = new MockMultipartFile(
			"image",
			"photo.png",
			"image/png",
			TestImages.png(8, 8)
		);

		assertThatThrownBy(() -> service.storeImage(file, "../outside"))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("invalid upload category");
	}

	@Test
	void rejectsBlankExtension() {
		FileStorageService service = new FileStorageService(uploadDirectory.toString(), "/uploads", 1024 * 1024, sanitizer);
		MockMultipartFile file = new MockMultipartFile(
			"image",
			"photo.",
			"image/png",
			TestImages.png(8, 8)
		);

		assertThatThrownBy(() -> service.storeImage(file, "profiles"))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("이미지 파일을 확인할 수 없습니다.");
	}
}
