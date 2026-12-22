package badamoyeo_api.common;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 최신순 목록을 이어 받을 위치. 받은 마지막 글의 (작성 시각, id) 이며, 다음 요청은 이보다 오래된 글만 받는다(키셋).
 * 작성 시각이 같은 글은 id 로 가른다. 화면은 값을 해석하지 않고 받은 그대로 돌려보낸다.
 */
public record ListCursor(LocalDateTime createdAt, long id) {
	private static final String INVALID = "목록을 이어 받을 위치가 올바르지 않습니다. 처음부터 다시 불러 주세요.";

	public String encode() {
		String raw = createdAt + "|" + id;
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	/** 비었으면 null(처음부터)이다. */
	public static ListCursor decode(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
			int separator = raw.lastIndexOf('|');
			LocalDateTime createdAt = LocalDateTime.parse(raw.substring(0, separator));
			if (!DateRange.storable(createdAt.toLocalDate())) {
				throw new IllegalArgumentException("out of range");
			}
			return new ListCursor(createdAt, Long.parseLong(raw.substring(separator + 1)));
		} catch (RuntimeException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID);
		}
	}
}
