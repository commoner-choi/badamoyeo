package badamoyeo_api.config;

import java.nio.file.Path;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
	private final Path uploadDirectory;
	private final String[] allowedOrigins;

	public WebConfig(
		@Value("${app.upload.directory:uploads}") String uploadDirectory,
		@Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins
	) {
		this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize();
		this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
			.map(String::trim)
			.filter(origin -> !origin.isBlank())
			.toArray(String[]::new);
	}

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		registry.addResourceHandler("/uploads/**")
			.addResourceLocations(uploadDirectory.toUri().toString() + "/");
	}

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/**")
			.allowedOrigins(allowedOrigins)
			.allowedMethods("GET", "POST", "PATCH", "DELETE", "OPTIONS")
			.allowedHeaders("*")
			// 화면은 다른 주소(5173)에서 뜨므로, 알려 주지 않으면 브라우저가 이 헤더를 화면 코드에 숨긴다.
			// 429 의 Retry-After 로 인증번호 다시 받기·AI 질문을 언제 다시 할 수 있는지 보여 준다.
			.exposedHeaders(HttpHeaders.RETRY_AFTER)
			.allowCredentials(true);
	}
}
