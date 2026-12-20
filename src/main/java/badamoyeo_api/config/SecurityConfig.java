package badamoyeo_api.config;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.auth.security.JwtAuthenticationFilter;

@Configuration
public class SecurityConfig {
	private final JwtAuthenticationFilter jwtAuthenticationFilter;
	private final ObjectMapper objectMapper;

	public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, ObjectMapper objectMapper) {
		this.jwtAuthenticationFilter = jwtAuthenticationFilter;
		this.objectMapper = objectMapper;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		return http
			.cors(Customizer.withDefaults())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(authorize -> authorize
				.requestMatchers(
					"/auth/signup",
					"/auth/signup/code",
					"/auth/password-reset",
					"/auth/password-reset/code",
					"/auth/login",
					"/auth/refresh",
					"/auth/logout",
					"/auth/oauth/**",
					"/dashboard/**",
					"/spots",
					"/spots/*",
					"/uploads/**"
				).permitAll()
				// Docker·로드밸런서가 로그인 없이 묻는 상태 확인. 다른 관리 주소는 열지 않는다(application.properties).
				.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
				.requestMatchers(HttpMethod.POST, "/ai/chat-completions").permitAll()
				.requestMatchers(HttpMethod.GET, "/spots/*/ai-analysis").permitAll()
				.requestMatchers("/admin/**").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/posts").permitAll()
				.requestMatchers(HttpMethod.GET, "/spots/*/posts").permitAll()
				.requestMatchers(HttpMethod.GET, "/posts/*").permitAll()
				.requestMatchers(HttpMethod.GET, "/posts/*/comments").permitAll()
				.requestMatchers(
					"/users/me/**",
					"/spots/*/favorite",
					"/posts/images",
					"/spots/*/posts",
					"/posts/*/likes",
					"/posts/*/comments",
					"/comments/*"
				).authenticated()
				.anyRequest().authenticated()
			)
			.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint((request, response, exception) -> {
				// 기본값은 본문 없는 403 이다. 화면은 401 을 받아야 토큰을 다시 발급받는다.
				response.setStatus(HttpStatus.UNAUTHORIZED.value());
				response.setContentType("application/json;charset=UTF-8");
				objectMapper.writeValue(response.getWriter(), Map.of("message", "로그인이 필요합니다."));
			}))
			.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
			.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
