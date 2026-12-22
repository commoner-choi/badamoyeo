package badamoyeo_api.auth.security;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.auth.dto.UserTokenState;
import badamoyeo_api.auth.mapper.AuthMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
	private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

	private final JwtTokenProvider jwtTokenProvider;
	private final AuthMapper authMapper;
	private final ObjectMapper objectMapper;

	public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, AuthMapper authMapper, ObjectMapper objectMapper) {
		this.jwtTokenProvider = jwtTokenProvider;
		this.authMapper = authMapper;
		this.objectMapper = objectMapper;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
		throws ServletException, IOException {
		String token = resolveBearerToken(request);

		try {
			if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
				AuthUser authUser = jwtTokenProvider.parseAccessToken(token);
				UserTokenState state = requireCurrent(authUser);
				UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
					authUser,
					null,
					List.of(new SimpleGrantedAuthority("ROLE_" + state.role()))
				);
				authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
				SecurityContextHolder.getContext().setAuthentication(authentication);
			}
		} catch (ResponseStatusException exception) {
			reject(response, exception.getStatusCode().value(), exception.getReason());
			return;
		} catch (DataAccessException exception) {
			// DB 가 잠깐 끊긴 것을 401 로 답하면 화면이 로그인이 풀린 줄 알고 로그아웃한다. 필터의 예외는 ApiExceptionHandler 까지 가지 않는다.
			log.error("Failed to read the token state", exception);
			reject(response, HttpStatus.SERVICE_UNAVAILABLE.value(), "일시적인 문제가 생겼습니다. 잠시 후 다시 시도해 주세요.");
			return;
		}

		filterChain.doFilter(request, response);
	}

	private void reject(HttpServletResponse response, int status, String message) throws IOException {
		SecurityContextHolder.clearContext();
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");
		objectMapper.writeValue(response.getWriter(), Map.of("message", message));
	}

	/**
	 * 서명과 만료만 보면 탈퇴했거나 비밀번호를 바꾼 뒤에도 토큰이 만료까지 통한다.
	 * 요청마다 사용자 한 줄을 PK 로 읽어 상태와 토큰 버전을 확인한다.
	 * 권한도 이 줄에서 읽는다. 토큰에 적힌 권한을 믿으면 관리자 권한을 뺏어도 토큰이 만료될 때까지 남는다.
	 */
	private UserTokenState requireCurrent(AuthUser authUser) {
		UserTokenState state = authMapper.findTokenState(authUser.userId());
		if (state == null || !"ACTIVE".equals(state.status()) || state.tokenVersion() != authUser.tokenVersion()) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.");
		}
		return state;
	}

	private String resolveBearerToken(HttpServletRequest request) {
		String authorization = request.getHeader("Authorization");
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			return null;
		}
		return authorization.substring(7);
	}
}
