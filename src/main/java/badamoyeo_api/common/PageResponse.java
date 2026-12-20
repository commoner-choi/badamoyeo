package badamoyeo_api.common;

import java.util.List;

public record PageResponse<T>(
	List<T> items,
	int page,
	int pageSize,
	long totalCount,
	boolean hasNext,
	/** 다음 글을 이어 받을 위치(cursor 파라미터로 그대로 보낸다). 더 없거나 이어 받기를 지원하지 않는 목록이면 null 이다. */
	String nextCursor
) {
	public static <T> PageResponse<T> of(List<T> items, int page, int pageSize, long totalCount) {
		return new PageResponse<>(items, page, pageSize, totalCount, (long) page * pageSize < totalCount, null);
	}

	public static <T> PageResponse<T> of(List<T> items, int page, int pageSize, long totalCount, ListCursor nextCursor) {
		return new PageResponse<>(items, page, pageSize, totalCount, nextCursor != null,
			nextCursor == null ? null : nextCursor.encode());
	}

	/** (page - 1) * pageSize 를 int 로 계산하면 큰 page 에서 음수가 되어 SQL 오류가 났다. 넘치면 빈 목록이 나오게 끝으로 보낸다. */
	public static int offset(int page, int pageSize) {
		return (int) Math.min((long) (page - 1) * pageSize, Integer.MAX_VALUE);
	}
}
