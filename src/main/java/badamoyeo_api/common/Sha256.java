package badamoyeo_api.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 같은 입력이면 같은 값이 나와 WHERE 로 찾을 수 있는 해시(소문자 hex). MySQL SHA2(값, 256)과 같다. */
public final class Sha256 {
	private Sha256() {
	}

	public static String hex(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 을 쓸 수 없습니다.", exception);
		}
	}
}
