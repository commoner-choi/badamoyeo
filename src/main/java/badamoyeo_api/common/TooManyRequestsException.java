package badamoyeo_api.common;

import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 429 와 함께 Retry-After(초)를 보내, 화면이나 클라이언트가 언제 다시 보낼지 알 수 있게 한다. */
public class TooManyRequestsException extends ResponseStatusException {
	private final HttpHeaders headers = new HttpHeaders();

	public TooManyRequestsException(String reason, Duration retryAfter) {
		super(HttpStatus.TOO_MANY_REQUESTS, reason);
		long seconds = Math.max(1, (retryAfter.toMillis() + 999) / 1000);
		headers.set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
	}

	@Override
	public HttpHeaders getHeaders() {
		return headers;
	}
}
