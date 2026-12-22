package badamoyeo_api.common;

import java.time.LocalDate;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * MySQL 의 DATE 와 DATETIME 은 1000년부터 9999년까지만 담는다.
 * 자바는 +999999999-12-31 도 날짜로 읽으므로, 그대로 SQL 에 넣으면 오류가 나 500 이 되었다.
 */
public final class DateRange {
	private DateRange() {
	}

	public static boolean storable(LocalDate date) {
		return date.getYear() >= 1000 && date.getYear() <= 9999;
	}

	/** 조회할 날짜. 고르지 않았으면 오늘, 담을 수 없는 날짜면 400 이다. */
	public static LocalDate orToday(LocalDate date) {
		return date == null ? LocalDate.now() : require(date);
	}

	/** 고르지 않은 날짜(null)는 그대로 둔다. */
	public static LocalDate require(LocalDate date) {
		if (date != null && !storable(date)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "날짜가 올바르지 않습니다.");
		}
		return date;
	}
}
