package badamoyeo_api.upload.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.support.TestImages;

/**
 * 올린 사진을 서버에서 다시 그려 저장한다.
 * 휴대폰 사진에는 찍은 위치(GPS)가 들어 있어, 그대로 저장하면 글을 보는 누구나 사진을 내려받아 위치를 알 수 있었다.
 */
class ImageSanitizerTest {
	private final ImageSanitizer sanitizer = new ImageSanitizer(2048, 40_000_000, 4_200_000, new Semaphore(2), Duration.ofSeconds(5));

	@Test
	void 사진에_든_위치_정보와_주석을_지운다() throws IOException {
		byte[] phone = TestImages.phoneJpeg(TestImages.solid(400, 300, BufferedImage.TYPE_INT_RGB), 1);
		assertThat(contains(phone, TestImages.GPS_TEXT)).isTrue();

		ImageSanitizer.CleanImage clean = sanitizer.clean(phone);

		assertThat(contains(clean.bytes(), TestImages.GPS_TEXT)).isFalse();
		assertThat(contains(clean.bytes(), "Exif")).isFalse();
		assertThat(clean.extension()).isEqualTo("jpg");
		assertThat(read(clean).getWidth()).isEqualTo(400);
	}

	@Test
	void 세로로_찍은_사진은_방향_정보대로_세워_저장한다() throws IOException {
		// 휴대폰은 사진을 가로로 저장하고 '90도 돌려 보라'(방향 6)고만 적는다. 방향 정보를 지우면 사진이 눕는다.
		BufferedImage stored = TestImages.solid(80, 40, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = stored.createGraphics();
		graphics.setColor(Color.RED);
		graphics.fillRect(0, 0, 20, 40); // 저장된 그림의 왼쪽 끝. 시계 방향으로 90도 돌리면 위쪽이 된다.
		graphics.dispose();

		BufferedImage upright = read(sanitizer.clean(TestImages.phoneJpeg(stored, 6)));

		assertThat(upright.getWidth()).isEqualTo(40);
		assertThat(upright.getHeight()).isEqualTo(80);
		assertThat(isRed(upright.getRGB(20, 8))).isTrue();
		assertThat(isRed(upright.getRGB(20, 70))).isFalse();
	}

	@Test
	void 큰_사진은_긴_변을_2048로_줄인다() throws IOException {
		BufferedImage resized = read(sanitizer.clean(TestImages.png(5000, 1000)));

		assertThat(resized.getWidth()).isEqualTo(2048);
		assertThat(resized.getHeight()).isEqualTo(410);
	}

	@Test
	void PNG는_PNG로_저장해_글자가_뭉개지지_않게_한다() {
		assertThat(sanitizer.clean(TestImages.png(100, 50)).extension()).isEqualTo("png");
	}

	@Test
	void WebP는_JPEG로_바꿔_저장한다() throws IOException {
		ImageSanitizer.CleanImage clean = sanitizer.clean(TestImages.webp());

		assertThat(clean.extension()).isEqualTo("jpg");
		assertThat(read(clean).getWidth()).isEqualTo(1);
	}

	@Test
	void GIF는_움직임을_지키려고_그대로_저장한다() {
		byte[] gif = TestImages.gif(30, 20);

		ImageSanitizer.CleanImage clean = sanitizer.clean(gif);

		assertThat(clean.extension()).isEqualTo("gif");
		assertThat(clean.bytes()).isEqualTo(gif);
	}

	@Test
	void 이름만_사진인_파일은_받지_않는다() {
		byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);

		assertThatThrownBy(() -> sanitizer.clean(html))
			.isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
				assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
				assertThat(exception.getReason()).isEqualTo("사진 파일이 아닙니다. jpg, png, gif, webp 사진을 올려 주세요.");
			});
	}

	@Test
	void 픽셀이_너무_많은_사진은_풀기_전에_거절한다() {
		// 작은 파일이라도 머리말에 20000x20000 이라고 적으면, 풀 때 1.6GB 를 차지한다(압축 폭탄).
		assertThatThrownBy(() -> sanitizer.clean(TestImages.pngHeaderOnly(20_000, 20_000)))
			.isInstanceOfSatisfying(ResponseStatusException.class, exception ->
				assertThat(exception.getReason()).isEqualTo("사진이 너무 큽니다. 4,000만 화소 이하 사진을 올려 주세요."));
	}

	@Test
	void WebP는_풀_때_메모리를_훨씬_많이_써서_더_작은_것만_받는다() {
		// 같은 1,200만 화소를 푸는 데 JPEG 는 힙 64MB 로 되지만 WebP 는 384MB 가 필요했다. 70KB 짜리 4천만 화소 WebP 두 장이면 힙 1GB 가 넘쳤다.
		assertThatThrownBy(() -> sanitizer.clean(TestImages.webpHeaderOnly(3000, 3000)))
			.isInstanceOfSatisfying(ResponseStatusException.class, exception ->
				assertThat(exception.getReason()).isEqualTo("사진이 너무 큽니다. 420만 화소 이하 사진을 올려 주세요."));
	}

	@Test
	void 동시에_처리하는_사진이_많으면_잠시_후_다시_시도하게_한다() throws InterruptedException {
		// 사진 한 장을 풀면 수십 MB 를 쓴다. 한꺼번에 몰려도 메모리가 넘치지 않게 동시에 푸는 수를 제한한다.
		Semaphore busy = new Semaphore(1);
		busy.acquire();
		ImageSanitizer limited = new ImageSanitizer(2048, 40_000_000, 4_200_000, busy, Duration.ofMillis(50));

		assertThatThrownBy(() -> limited.clean(TestImages.png(10, 10)))
			.isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
				assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
				assertThat(exception.getReason()).isEqualTo("사진을 올리는 사람이 많습니다. 잠시 후 다시 시도해 주세요.");
			});
	}

	private static BufferedImage read(ImageSanitizer.CleanImage clean) throws IOException {
		return ImageIO.read(new ByteArrayInputStream(clean.bytes()));
	}

	private static boolean isRed(int rgb) {
		Color color = new Color(rgb);
		return color.getRed() > 180 && color.getGreen() < 90 && color.getBlue() < 90;
	}

	private static boolean contains(byte[] bytes, String text) {
		return new String(bytes, StandardCharsets.ISO_8859_1).contains(text);
	}
}
