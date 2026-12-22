package badamoyeo_api.support;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

/** 테스트용 진짜 이미지 파일. 서버가 파일 내용을 읽어 확인하므로 아무 바이트나 올릴 수 없다. */
public final class TestImages {
	/** 휴대폰 사진에 붙는 위치 정보를 흉내 낸 글자. 저장된 파일에 남으면 안 된다. */
	public static final String GPS_TEXT = "GPS 37.5665N 126.9780E";

	private TestImages() {
	}

	public static byte[] png(int width, int height) {
		return write(solid(width, height, BufferedImage.TYPE_INT_RGB), "png");
	}

	public static byte[] gif(int width, int height) {
		return write(solid(width, height, BufferedImage.TYPE_INT_RGB), "gif");
	}

	public static byte[] jpeg(BufferedImage image) {
		return write(image, "jpg");
	}

	/** 휴대폰 사진처럼 EXIF(방향 + 위치 정보 글자)와 주석을 붙인 JPEG. */
	public static byte[] phoneJpeg(BufferedImage image, int orientation) {
		byte[] plain = jpeg(image);
		// APP0(JFIF) 뒤에 넣는다. SOI(2) + 마커(2) + 길이.
		int insertAt = 4 + (((plain[4] & 0xff) << 8) | (plain[5] & 0xff));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(plain, 0, insertAt);
		writeSegment(out, 0xE1, exif(orientation));
		writeSegment(out, 0xFE, ("COMMENT " + GPS_TEXT).getBytes(StandardCharsets.US_ASCII));
		out.write(plain, insertAt, plain.length - insertAt);
		return out.toByteArray();
	}

	/** 머리말에 가로·세로만 적고 픽셀은 없는 PNG. 서버가 풀기 전에 크기만 보고 거절해야 한다. */
	public static byte[] pngHeaderOnly(int width, int height) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
		ByteBuffer ihdr = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 2)
			.put((byte) 0).put((byte) 0).put((byte) 0);
		writeChunk(out, "IHDR", ihdr.array());
		writeChunk(out, "IEND", new byte[0]);
		return out.toByteArray();
	}

	/** 크기만 적힌 무손실 WebP. 크기는 (가로-1) 14비트와 (세로-1) 14비트를 리틀 엔디언으로 적는다. */
	public static byte[] webpHeaderOnly(int width, int height) {
		return java.nio.ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN)
			.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(18)
			.put("WEBPVP8L".getBytes(StandardCharsets.US_ASCII)).putInt(5)
			.put((byte) 0x2f).putInt((width - 1) | (height - 1) << 14)
			.array();
	}

	/** 가장 작은 WebP(1x1). */
	public static byte[] webp() {
		return java.util.Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
	}

	public static BufferedImage solid(int width, int height, int type) {
		BufferedImage image = new BufferedImage(width, height, type);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(new Color(30, 120, 200));
		graphics.fillRect(0, 0, width, height);
		graphics.dispose();
		return image;
	}

	private static byte[] exif(int orientation) {
		ByteBuffer tiff = ByteBuffer.allocate(26);
		tiff.put((byte) 'M').put((byte) 'M').putShort((short) 0x2A).putInt(8);
		tiff.putShort((short) 1);
		tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
		tiff.putInt(0);
		ByteArrayOutputStream payload = new ByteArrayOutputStream();
		payload.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
		payload.writeBytes(tiff.array());
		payload.writeBytes(GPS_TEXT.getBytes(StandardCharsets.US_ASCII));
		return payload.toByteArray();
	}

	private static void writeSegment(ByteArrayOutputStream out, int marker, byte[] payload) {
		int length = payload.length + 2;
		out.write(0xFF);
		out.write(marker);
		out.write(length >> 8);
		out.write(length & 0xff);
		out.writeBytes(payload);
	}

	private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
		byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
		out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
		out.writeBytes(typeBytes);
		out.writeBytes(data);
		CRC32 crc = new CRC32();
		crc.update(typeBytes);
		crc.update(data);
		out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
	}

	private static byte[] write(BufferedImage image, String format) {
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			if (!ImageIO.write(image, format, out)) {
				throw new IllegalStateException(format + " 로 쓸 수 없습니다.");
			}
			return out.toByteArray();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
