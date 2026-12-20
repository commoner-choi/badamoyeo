package badamoyeo_api.common;

/**
 * 사용자가 입력한 검색어를 LIKE 에 넣을 때 쓴다. % 와 _ 는 LIKE 에서 아무 글자나 뜻하므로
 * '!' 를 앞에 붙여 글자 그대로 찾게 한다. 매퍼는 LIKE ... ESCAPE '!' 로 받는다.
 * 백슬래시 대신 '!' 를 쓰는 것은 MySQL 의 NO_BACKSLASH_ESCAPES 설정에 따라 뜻이 바뀌지 않게 하기 위해서다.
 */
public final class LikeKeyword {
	private LikeKeyword() {
	}

	/** 앞뒤 공백을 없애고 LIKE 특수 문자를 막는다. 비었으면 null(조건 없음)이다. */
	public static String of(String keyword) {
		if (keyword == null || keyword.isBlank()) {
			return null;
		}
		return keyword.trim()
			.replace("!", "!!")
			.replace("%", "!%")
			.replace("_", "!_");
	}
}
