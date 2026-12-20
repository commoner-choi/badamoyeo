package badamoyeo_api.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class RequestRateLimiterTest {
	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-20T03:00:00Z"));
	private final RequestRateLimiter limiter = new RequestRateLimiter(3, Duration.ofMinutes(1), clock);

	@Test
	void 한도까지는_받고_넘으면_언제_다시_되는지_알려_준다() {
		assertThat(limiter.tryAcquire("a")).isEmpty();
		clock.advance(Duration.ofSeconds(20));
		assertThat(limiter.tryAcquire("a")).isEmpty();
		assertThat(limiter.tryAcquire("a")).isEmpty();

		// 첫 요청이 1분 창을 벗어나는 때(40초 뒤)부터 다시 된다.
		assertThat(limiter.tryAcquire("a")).contains(Duration.ofSeconds(40));
	}

	@Test
	void 창이_지나면_다시_받는다() {
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire("a");
		}
		clock.advance(Duration.ofMinutes(1));

		assertThat(limiter.tryAcquire("a")).isEmpty();
	}

	@Test
	void 막힌_요청은_세지_않는다() {
		for (int i = 0; i < 10; i++) {
			limiter.tryAcquire("a");
		}
		clock.advance(Duration.ofMinutes(1));

		// 막힌 7번까지 셌다면 1분 뒤에도 막혀 있다.
		assertThat(limiter.tryAcquire("a")).isEmpty();
	}

	@Test
	void 사용자마다_따로_센다() {
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire("a");
		}

		assertThat(limiter.tryAcquire("b")).isEmpty();
	}

	@Test
	void 오래_쉰_사용자의_기록은_지워_메모리가_늘지_않는다() {
		limiter.tryAcquire("a");
		limiter.tryAcquire("b");
		clock.advance(Duration.ofSeconds(30));
		limiter.tryAcquire("b");
		clock.advance(Duration.ofSeconds(31));

		limiter.evictIdle();

		assertThat(limiter.trackedKeys()).isEqualTo(1);
	}

	private static final class MutableClock extends Clock {
		private Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public java.time.ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}
	}
}
