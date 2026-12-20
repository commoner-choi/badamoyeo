package badamoyeo_api.ai.config;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import badamoyeo_api.common.RequestRateLimiter;

/**
 * AI 챗봇은 질문마다 유료 AI 를 부른다. 로그인 없이도 쓸 수 있으므로 한 사람(로그인했으면 사용자, 아니면 IP)이
 * 1분에 보낼 수 있는 질문 수를 정해, 한 사람이 비용과 AI 사용 한도를 다 쓰지 못하게 한다.
 */
@Configuration
public class ChatRateLimitConfig {
	@Bean
	public RequestRateLimiter chatRateLimiter(@Value("${app.ai.chat.limit-per-minute:10}") int limitPerMinute) {
		return new RequestRateLimiter(limitPerMinute, Duration.ofMinutes(1), Clock.systemUTC());
	}
}
