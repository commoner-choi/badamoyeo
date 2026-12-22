package badamoyeo_api.config;

import java.io.IOException;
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
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;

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
				// 서버가 오류 응답을 만들려고 안에서 다시 부르는 /error 다. 막으면 잘못된 주소(400)가 "로그인이 필요합니다"(401)로 바뀐다.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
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
			.exceptionHandling(exceptions -> exceptions
				// 기본값은 본문 없는 403 이다. 화면은 401 을 받아야 토큰을 다시 발급받는다.
				.authenticationEntryPoint((request, response, exception) ->
					writeError(response, HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."))
				// 기본값은 sendError(403) 이다. 서버가 /error 로 다시 처리하면서 로그인 정보가 사라져 401 로 바뀐다.
				.accessDeniedHandler((request, response, exception) ->
					writeError(response, HttpStatus.FORBIDDEN, "이 기능을 사용할 권한이 없습니다.")))
			.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
			.build();
	}

	private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
		response.setStatus(status.value());
		response.setContentType("application/json;charset=UTF-8");
		objectMapper.writeValue(response.getWriter(), Map.of("message", message));
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
