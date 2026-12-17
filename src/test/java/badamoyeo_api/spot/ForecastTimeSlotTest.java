package badamoyeo_api.spot;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import badamoyeo_api.spot.dto.ForecastTimeSlot;

class ForecastTimeSlotTest {
	private static final LocalDate TODAY = LocalDate.of(2026, 7, 1);
	private static final LocalDateTime MORNING = TODAY.atTime(11, 59);
	private static final LocalDateTime AFTERNOON = TODAY.atTime(12, 0);

	@Test
	void 시간대를_고르지_않으면_오늘은_지금_시간대를_쓴다() {
		assertThat(ForecastTimeSlot.preferred(null, TODAY, MORNING)).isEqualTo("오전");
		assertThat(ForecastTimeSlot.preferred(null, TODAY, AFTERNOON)).isEqualTo("오후");
	}

	@Test
	void 다른_날짜는_지금_시각과_관계없다() {
		assertThat(ForecastTimeSlot.preferred(null, TODAY.plusDays(1), AFTERNOON)).isNull();
	}

	@Test
	void 사용자가_고른_시간대가_우선이다() {
		assertThat(ForecastTimeSlot.preferred("오전", TODAY, AFTERNOON)).isEqualTo("오전");
	}
}
