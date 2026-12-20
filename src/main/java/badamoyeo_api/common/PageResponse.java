package badamoyeo_api.common;

import java.util.List;

public record PageResponse<T>(
	List<T> items,
	int page,
	int pageSize,
	long totalCount,
	boolean hasNext
) {
	public static <T> PageResponse<T> of(List<T> items, int page, int pageSize, long totalCount) {
		return new PageResponse<>(items, page, pageSize, totalCount, (long) page * pageSize < totalCount);
	}

	/** (page - 1) * pageSize 를 int 로 계산하면 큰 page 에서 음수가 되어 SQL 오류가 났다. 넘치면 빈 목록이 나오게 끝으로 보낸다. */
	public static int offset(int page, int pageSize) {
		return (int) Math.min((long) (page - 1) * pageSize, Integer.MAX_VALUE);
	}
}
