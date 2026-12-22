package badamoyeo_api.ingestion.dto;

import java.util.List;

/**
 * 카테고리 하나의 수집 결과.
 *
 * <p>기존에는 {@code experience/fetchedCount/savedCount} 뿐이라 "몇 건 저장했다"는 말은 할 수 있어도
 * "받아야 할 것 중 몇 %를 받았는가", "재시도와 분할이 몇 번 일어났는가"에 답할 수 없었다.
 * 수집 품질을 수치로 남기기 위해 측정값을 함께 싣는다.
 */
public record IngestionResult(
	String experience,
	int totalCount,
	int fetchedCount,
	int savedCount,
	int requestCount,
	int retryCount,
	int splitCount,
	List<FailedRange> failedRanges,
	/** 받았지만 이름·좌표·날짜가 비었거나 잘못돼 저장하지 않은 줄 수 */
	int skippedCount,
	/** 공공 API 장애로 보고 도중에 멈췄는지 */
	boolean serverDown
) {

	public static IngestionResult empty(String experience, String reason) {
		return new IngestionResult(experience, 0, 0, 0, 0, 0, 0,
			List.of(new FailedRange(1, 0, reason)), 0, false);
	}

	public boolean complete() {
		return failedRanges.isEmpty();
	}

	/** 서버가 알려준 전체 건수 대비 실제로 받아낸 비율. 수집 성공률 지표로 그대로 쓴다. */
	public double coverage() {
		if (totalCount <= 0) {
			// 0건이 정상 응답인 날과, 하나도 받지 못해 전체 건수를 모르는 날을 구분한다.
			return complete() ? 1.0 : 0.0;
		}
		return (double) fetchedCount / totalCount;
	}

	public int lostRowCount() {
		return failedRanges.stream().mapToInt(range -> Math.max(range.size(), 0)).sum();
	}
}
