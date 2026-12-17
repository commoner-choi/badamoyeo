package badamoyeo_api.spot.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class ForecastTimeSlot {
	private static final Set<String> SUPPORTED_VALUES = Set.of("오전", "오후", "일");

	private ForecastTimeSlot() {
	}

	public static String normalize(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String normalized = value.trim();
		if (!SUPPORTED_VALUES.contains(normalized)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unsupported timeSlot: " + value);
		}
		return normalized;
	}

	/** 순위와 대표 예보에 먼저 쓸 시간대. 고르지 않았으면 오늘만 지금 시각에 맞추고, 정할 근거가 없으면 null. */
	public static String preferred(String requested, LocalDate targetDate, LocalDateTime now) {
		String normalized = normalize(requested);
		if (normalized != null || !now.toLocalDate().equals(targetDate)) {
			return normalized;
		}
		return now.getHour() < 12 ? "오전" : "오후";
	}
}
