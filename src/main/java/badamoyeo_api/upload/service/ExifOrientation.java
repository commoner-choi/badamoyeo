package badamoyeo_api.upload.service;

import java.awt.geom.AffineTransform;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * JPEG EXIF 의 방향 값(1~8)을 읽고, 그 방향대로 그림을 세우는 변환을 만든다.
 * 휴대폰은 세로 사진도 센서 방향(가로)으로 저장하고 '이만큼 돌려 보라'고만 적는다.
 */
final class ExifOrientation {
	private static final int TAG_ORIENTATION = 0x0112;

	private ExifOrientation() {
	}

	/** 방향 값을 찾지 못하거나 값이 이상하면 1(그대로)이다. */
	static int read(byte[] jpeg) {
		try {
			int position = 2; // SOI 다음
			while (position + 4 <= jpeg.length && (jpeg[position] & 0xFF) == 0xFF) {
				int marker = jpeg[position + 1] & 0xFF;
				if (marker == 0xDA || marker == 0xD9) {
					return 1; // 픽셀 데이터가 시작되면 더 볼 머리말이 없다.
				}
				int length = ((jpeg[position + 2] & 0xFF) << 8) | (jpeg[position + 3] & 0xFF);
				int payload = position + 4;
				if (marker == 0xE1 && length >= 8 && isExif(jpeg, payload)) {
					return orientation(ByteBuffer.wrap(jpeg, payload + 6, length - 2 - 6).slice());
				}
				position += 2 + length;
			}
		} catch (RuntimeException ignored) {
			// 깨진 EXIF 때문에 사진을 거절하지는 않는다. 방향만 모를 뿐이다.
		}
		return 1;
	}

	/** 저장된 그림(width x height)을 바로 세운 좌표로 옮긴다. */
	static AffineTransform transform(int orientation, int width, int height) {
		return switch (orientation) {
			case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0); // 좌우 뒤집기
			case 3 -> new AffineTransform(-1, 0, 0, -1, width, height); // 180도
			case 4 -> new AffineTransform(1, 0, 0, -1, 0, height); // 위아래 뒤집기
			case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0); // 대각선 뒤집기
			case 6 -> new AffineTransform(0, 1, -1, 0, height, 0); // 시계 방향 90도
			case 7 -> new AffineTransform(0, -1, -1, 0, height, width); // 반대 대각선 뒤집기
			case 8 -> new AffineTransform(0, -1, 1, 0, 0, width); // 반시계 방향 90도
			default -> new AffineTransform();
		};
	}

	private static boolean isExif(byte[] bytes, int offset) {
		return bytes[offset] == 'E' && bytes[offset + 1] == 'x' && bytes[offset + 2] == 'i' && bytes[offset + 3] == 'f'
			&& bytes[offset + 4] == 0 && bytes[offset + 5] == 0;
	}

	private static int orientation(ByteBuffer tiff) {
		tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
		int ifd = tiff.getInt(4);
		int entries = tiff.getShort(ifd) & 0xFFFF;
		for (int i = 0; i < entries; i++) {
			int entry = ifd + 2 + i * 12;
			if ((tiff.getShort(entry) & 0xFFFF) == TAG_ORIENTATION) {
				int value = tiff.getShort(entry + 8) & 0xFFFF;
				return value >= 1 && value <= 8 ? value : 1;
			}
		}
		return 1;
	}
}
