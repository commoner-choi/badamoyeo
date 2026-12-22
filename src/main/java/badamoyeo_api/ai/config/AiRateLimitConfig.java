package badamoyeo_api.ai.config;

import java.time.Clock;
import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.common.RequestRateLimiter;

/**
 * AI 챗봇과 장소별 분석은 로그인 없이도 유료 AI 를 부른다. 한 사람(로그인했으면 사용자, 아니면 IP)이 1분에
 * AI 를 부를 수 있는 횟수를 정해, 한 사람이 비용과 AI 사용 한도를 다 쓰지 못하게 한다.
 * 분석을 여러 번 열었다고 챗봇까지 막히지 않게 둘을 따로 센다.
 */
@Configuration
public class AiRateLimitConfig {
	@Bean
	public RequestRateLimiter chatRateLimiter(@Value("${app.ai.chat.limit-per-minute:10}") int limitPerMinute) {
		return new RequestRateLimiter(limitPerMinute, Duration.ofMinutes(1), Clock.systemUTC());
	}

	@Bean
	public RequestRateLimiter analysisRateLimiter(@Value("${app.ai.analysis.limit-per-minute:10}") int limitPerMinute) {
		return new RequestRateLimiter(limitPerMinute, Duration.ofMinutes(1), Clock.systemUTC());
	}

	/**
	 * 로그인했으면 사용자로, 아니면 IP 로 센다. 프록시 뒤에 둘 때는 server.forward-headers-strategy 를 켜야
	 * getRemoteAddr() 가 프록시가 아닌 실제 접속 IP 가 된다(docs/ai.md 의 "AI 챗봇").
	 */
	public static String clientKey(AuthUser authUser, HttpServletRequest httpRequest) {
		return authUser != null ? "user:" + authUser.userId() : "ip:" + httpRequest.getRemoteAddr();
	}
}
