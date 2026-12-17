package badamoyeo_api.common;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
	private static final String INVALID_REQUEST = "요청 값이 올바르지 않습니다.";
	private static final String TEMPORARY_FAILURE = "일시적인 문제가 생겼습니다. 잠시 후 다시 시도해 주세요.";

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException exception) {
		if (exception.getStatusCode().is5xxServerError()) {
			// 외부 API 응답이나 설정 이름이 섞일 수 있어 원인은 로그에만 남긴다.
			log.error("Request failed", exception);
			return ResponseEntity.status(exception.getStatusCode()).body(Map.of("message", TEMPORARY_FAILURE));
		}
		String message = exception.getReason() == null ? INVALID_REQUEST : exception.getReason();
		return ResponseEntity.status(exception.getStatusCode()).body(Map.of("message", message));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
		String message = exception.getBindingResult().getFieldErrors().stream()
			.findFirst()
			.map(error -> error.getDefaultMessage())
			.orElse(INVALID_REQUEST);
		return ResponseEntity.badRequest().body(Map.of("message", message));
	}

	@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
	public ResponseEntity<Map<String, String>> handleUnreadableRequest(Exception exception) {
		return ResponseEntity.badRequest().body(Map.of("message", INVALID_REQUEST));
	}

	@ExceptionHandler(MultipartException.class)
	public ResponseEntity<Map<String, String>> handleMultipart(MultipartException exception) {
		return ResponseEntity.badRequest().body(Map.of("message", "이미지를 올리지 못했습니다. 다시 시도해 주세요."));
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<Map<String, String>> handleMaxUploadSize(MaxUploadSizeExceededException exception) {
		return ResponseEntity.badRequest().body(Map.of("message", "이미지 용량이 너무 큽니다."));
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<Map<String, String>> handleNoResourceFound(NoResourceFoundException exception) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "찾을 수 없는 주소입니다."));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Map<String, String>> handleException(Exception exception) {
		// 필수 값 누락, 지원하지 않는 메서드처럼 Spring 이 상태 코드를 정해 둔 요청 오류다.
		if (exception instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
			return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", INVALID_REQUEST));
		}
		log.error("Unhandled exception", exception);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(Map.of("message", TEMPORARY_FAILURE));
	}
}
