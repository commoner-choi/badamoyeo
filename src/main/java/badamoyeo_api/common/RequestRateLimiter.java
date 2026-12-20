package badamoyeo_api.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * 키(사용자 또는 IP)마다 최근 window 동안 받은 요청 시각을 기억해 limit 번까지만 받는다(슬라이딩 윈도 로그).
 * 고정 창(분 단위로 끊는 방식)은 창 경계에서 한도의 두 배가 몰릴 수 있어 쓰지 않았다.
 * 키마다 시각을 최대 limit 개만 두고, 쉬는 키는 주기적으로 지워 메모리가 늘지 않는다.
 * 서버 한 대의 메모리에 두므로 서버를 여러 대로 늘리면 대수만큼 한도가 늘어난다. 그때는 Redis 같은 공유 저장소로 옮긴다.
 */
public class RequestRateLimiter {
	private final int limit;
	private final Duration window;
	private final Clock clock;
	private final ConcurrentHashMap<String, Deque<Instant>> hits = new ConcurrentHashMap<>();

	public RequestRateLimiter(int limit, Duration window, Clock clock) {
		if (limit < 1) {
			throw new IllegalArgumentException("limit 은 1 이상이어야 합니다.");
		}
		this.limit = limit;
		this.window = window;
		this.clock = clock;
	}

	/** 받으면 비어 있고, 막으면 다시 보낼 수 있을 때까지 남은 시간을 돌려준다. 막은 요청은 세지 않는다. */
	public Optional<Duration> tryAcquire(String key) {
		Instant now = clock.instant();
		Duration[] retryAfter = new Duration[1];
		// compute 는 같은 키에 대해 한 번에 하나만 실행되므로 동시에 들어온 요청이 한도를 넘지 못한다.
		hits.compute(key, (ignored, times) -> {
			Deque<Instant> recent = times == null ? new ArrayDeque<>() : times;
			dropExpired(recent, now);
			if (recent.size() >= limit) {
				retryAfter[0] = Duration.between(now, recent.peekFirst().plus(window));
			} else {
				recent.addLast(now);
			}
			return recent;
		});
		return Optional.ofNullable(retryAfter[0]);
	}

	@Scheduled(fixedDelayString = "PT10M")
	public void evictIdle() {
		Instant now = clock.instant();
		for (String key : hits.keySet()) {
			hits.computeIfPresent(key, (ignored, times) -> {
				dropExpired(times, now);
				return times.isEmpty() ? null : times;
			});
		}
	}

	int trackedKeys() {
		return hits.size();
	}

	private void dropExpired(Deque<Instant> times, Instant now) {
		Instant windowStart = now.minus(window);
		while (!times.isEmpty() && !times.peekFirst().isAfter(windowStart)) {
			times.pollFirst();
		}
	}
}
