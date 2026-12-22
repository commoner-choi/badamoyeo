package badamoyeo_api.upload.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 올린 사진을 서버에서 다시 그려 저장한다.
 * - 휴대폰 사진의 EXIF 에는 찍은 위치(GPS)와 기기 정보가 들어 있다. 다시 그리면 픽셀만 남고 이런 정보는 모두 빠진다.
 * - 파일 이름과 브라우저가 알려 준 형식이 아니라 내용(앞 바이트)으로 형식을 정하고, 실제로 풀리는지 확인한다.
 * - 긴 변을 maxEdge 로 줄여 목록이 원본 수 MB 를 받지 않게 한다.
 * - EXIF 를 지우면 '돌려 보라'는 방향 정보도 사라지므로, 그 방향대로 미리 돌려 저장한다.
 * GIF 는 움직임을 지키려고 내용만 확인하고 그대로 둔다. 그래서 편집 프로그램이 넣은 주석이나 XMP 는 남는다.
 */
public class ImageSanitizer {
	private static final String NOT_IMAGE = "사진 파일이 아닙니다. jpg, png, gif, webp 사진을 올려 주세요.";
	private static final float JPEG_QUALITY = 0.85f;

	private final int maxEdge;
	private final long maxPixels;
	private final long maxWebpPixels;
	private final Semaphore decoding;
	private final Duration waitForSlot;

	/**
	 * @param maxWebpPixels WebP 는 푸는 라이브러리(TwelveMonkeys)가 건너뛰며 읽지 못해 같은 크기의 JPEG 보다 힙을 여러 배 쓴다.
	 * @param decoding 동시에 풀 수 있는 사진 수. 사진 한 장을 풀면 수십 MB 를 쓰므로 몰려도 메모리가 넘치지 않게 막는다.
	 */
	public ImageSanitizer(int maxEdge, long maxPixels, long maxWebpPixels, Semaphore decoding, Duration waitForSlot) {
		this.maxEdge = maxEdge;
		this.maxPixels = maxPixels;
		this.maxWebpPixels = maxWebpPixels;
		this.decoding = decoding;
		this.waitForSlot = waitForSlot;
	}

	public record CleanImage(byte[] bytes, String extension) {
	}

	public CleanImage clean(byte[] original) {
		Format format = Format.detect(original);
		if (format == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, NOT_IMAGE);
		}
		acquireSlot();
		try {
			return clean(original, format);
		} finally {
			decoding.release();
		}
	}

	private CleanImage clean(byte[] original, Format format) {
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(original))) {
			ImageReader reader = readerFor(format);
			try {
				reader.setInput(input, true, true);
				int width = reader.getWidth(0);
				int height = reader.getHeight(0);
				// 머리말의 크기만 보고 거절한다. 픽셀을 풀고 나서는 이미 메모리를 쓴 뒤다.
				long limit = format == Format.WEBP ? maxWebpPixels : maxPixels;
				if ((long) width * height > limit) {
					throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"사진이 너무 큽니다. %,d만 화소 이하 사진을 올려 주세요.".formatted(limit / 10_000));
				}
				if (format == Format.GIF) {
					reader.read(0);
					return new CleanImage(original, "gif");
				}
				ImageReadParam param = reader.getDefaultReadParam();
				// 아주 큰 사진은 건너뛰며 읽어 메모리를 줄인다. 그래도 maxEdge 이상은 남겨 아래에서 부드럽게 줄인다.
				int step = Math.max(1, Math.max(width, height) / maxEdge);
				param.setSourceSubsampling(step, step, 0, 0);
				BufferedImage decoded = reader.read(0, param);
				int orientation = format == Format.JPEG ? ExifOrientation.read(original) : 1;
				boolean keepAlpha = decoded.getColorModel().hasAlpha() && format != Format.JPEG;
				BufferedImage upright = redraw(decoded, orientation, keepAlpha);
				String extension = format == Format.PNG || keepAlpha ? "png" : "jpg";
				return new CleanImage(encode(upright, extension), extension);
			} finally {
				reader.dispose();
			}
		} catch (IOException | RuntimeException exception) {
			if (exception instanceof ResponseStatusException status) {
				throw status;
			}
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사진을 읽을 수 없습니다. 다른 사진을 올려 주세요.", exception);
		}
	}

	private void acquireSlot() {
		try {
			if (!decoding.tryAcquire(waitForSlot.toMillis(), TimeUnit.MILLISECONDS)) {
				throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "사진을 올리는 사람이 많습니다. 잠시 후 다시 시도해 주세요.");
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "사진을 올리는 사람이 많습니다. 잠시 후 다시 시도해 주세요.");
		}
	}

	private static ImageReader readerFor(Format format) {
		Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.readerName);
		if (!readers.hasNext()) {
			throw new IllegalStateException(format.readerName + " 를 읽을 수 없습니다.");
		}
		return readers.next();
	}

	/** 방향대로 돌리고 긴 변을 maxEdge 이하로 줄여 새 그림에 그린다. 새 그림에는 원본의 메타데이터가 없다. */
	private BufferedImage redraw(BufferedImage source, int orientation, boolean keepAlpha) {
		boolean swap = orientation >= 5 && orientation <= 8;
		int uprightWidth = swap ? source.getHeight() : source.getWidth();
		int uprightHeight = swap ? source.getWidth() : source.getHeight();
		double scale = Math.min(1.0, (double) maxEdge / Math.max(uprightWidth, uprightHeight));
		int width = Math.max(1, (int) Math.round(uprightWidth * scale));
		int height = Math.max(1, (int) Math.round(uprightHeight * scale));

		BufferedImage target = new BufferedImage(width, height, keepAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = target.createGraphics();
		try {
			if (!keepAlpha) {
				// JPEG 에는 투명이 없다. 투명한 곳은 검게 나오지 않게 흰색으로 채운다.
				graphics.setColor(Color.WHITE);
				graphics.fillRect(0, 0, width, height);
			}
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			AffineTransform transform = AffineTransform.getScaleInstance(scale, scale);
			transform.concatenate(ExifOrientation.transform(orientation, source.getWidth(), source.getHeight()));
			graphics.drawImage(source, transform, null);
		} finally {
			graphics.dispose();
		}
		return target;
	}

	private static byte[] encode(BufferedImage image, String extension) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		if (extension.equals("png")) {
			ImageIO.write(image, "png", out);
			return out.toByteArray();
		}
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
			writer.setOutput(output);
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(JPEG_QUALITY);
			writer.write(null, new IIOImage(image, null, null), param);
		} finally {
			writer.dispose();
		}
		return out.toByteArray();
	}

	/** 파일 앞 바이트(매직 넘버)로 정한 형식. */
	enum Format {
		JPEG("jpeg"),
		PNG("png"),
		GIF("gif"),
		WEBP("webp");

		private final String readerName;

		Format(String readerName) {
			this.readerName = readerName;
		}

		static Format detect(byte[] bytes) {
			if (startsWith(bytes, 0, 0xFF, 0xD8, 0xFF)) {
				return JPEG;
			}
			if (startsWith(bytes, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
				return PNG;
			}
			if (startsWith(bytes, 0, 'G', 'I', 'F', '8')) {
				return GIF;
			}
			if (startsWith(bytes, 0, 'R', 'I', 'F', 'F') && startsWith(bytes, 8, 'W', 'E', 'B', 'P')) {
				return WEBP;
			}
			return null;
		}

		private static boolean startsWith(byte[] bytes, int offset, int... expected) {
			if (bytes == null || bytes.length < offset + expected.length) {
				return false;
			}
			for (int i = 0; i < expected.length; i++) {
				if ((bytes[offset + i] & 0xFF) != expected[i]) {
					return false;
				}
			}
			return true;
		}
	}
}
