package badamoyeo_api.ingestion.fetch;

import java.util.List;

import badamoyeo_api.ingestion.dto.FailedRange;

/**
 * 한 카테고리 수집을 끝낸 뒤의 측정값.
 *
 * <p>기존 구현은 성공/실패가 로그로만 남아 "수집 성공률이 얼마인가"에 답할 수 없었다.
 * 수집기가 스스로 세어서 값으로 돌려준다.
 */
public record BlockFetchOutcome(
	int totalCount,
	int fetchedCount,
	int requestCount,
	int retryCount,
	int splitCount,
	List<FailedRange> failedRanges,
	/** 블록이 잇달아 실패해 서버 장애로 보고 도중에 멈췄다. */
	boolean serverDown
) {

	public boolean complete() {
		return failedRanges.isEmpty();
	}

	/** 서버가 알려준 전체 건수 대비 실제로 받아낸 비율. */
	public double coverage() {
		if (totalCount <= 0) {
			// 0건이 정상 응답인 날과, 하나도 받지 못해 전체 건수를 모르는 날을 구분한다.
			return complete() ? 1.0 : 0.0;
		}
		return (double) fetchedCount / totalCount;
	}

	public int lostRowCount() {
		return failedRanges.stream().mapToInt(FailedRange::size).sum();
	}
}
