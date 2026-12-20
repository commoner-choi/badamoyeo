package badamoyeo_api.user.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import badamoyeo_api.auth.controller.RefreshTokenCookies;
import badamoyeo_api.auth.dto.AccessTokenResponse;
import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.common.PageResponse;
import badamoyeo_api.post.dto.PostListResponse;
import badamoyeo_api.spot.dto.SpotCardResponse;
import badamoyeo_api.user.dto.UserDeleteRequest;
import badamoyeo_api.user.dto.UserPasswordChangeRequest;
import badamoyeo_api.user.dto.UserProfileResponse;
import badamoyeo_api.user.dto.UserUpdateRequest;
import badamoyeo_api.user.service.UserService;

@RestController
public class UserController {
	private final UserService userService;
	private final RefreshTokenCookies refreshTokenCookies;

	public UserController(UserService userService, RefreshTokenCookies refreshTokenCookies) {
		this.userService = userService;
		this.refreshTokenCookies = refreshTokenCookies;
	}

	@GetMapping("/users/me")
	public UserProfileResponse me(@AuthenticationPrincipal AuthUser authUser) {
		return userService.findMe(authUser.userId());
	}

	@GetMapping("/users/me/posts")
	public PageResponse<PostListResponse> myPosts(
		@AuthenticationPrincipal AuthUser authUser,
		@RequestParam(defaultValue = "1") int page,
		@RequestParam(defaultValue = "20") int pageSize,
		@RequestParam(required = false) String cursor
	) {
		return userService.findMyPosts(authUser.userId(), page, pageSize, cursor);
	}

	@GetMapping("/users/me/favorite-spots")
	public PageResponse<SpotCardResponse> myFavoriteSpots(
		@AuthenticationPrincipal AuthUser authUser,
		@RequestParam(defaultValue = "1") int page,
		@RequestParam(defaultValue = "20") int pageSize,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate targetDate,
		@RequestParam(required = false) String timeSlot
	) {
		return userService.findMyFavoriteSpots(authUser.userId(), page, pageSize, targetDate, timeSlot);
	}

	@PatchMapping("/users/me")
	public UserProfileResponse updateMe(
		@AuthenticationPrincipal AuthUser authUser,
		@RequestBody UserUpdateRequest request
	) {
		return userService.updateMe(authUser.userId(), request);
	}

	/** 다른 기기의 로그인을 끊었으므로, 바꾼 기기는 여기서 받은 새 토큰으로 로그인을 이어 간다. */
	@PatchMapping("/users/me/password")
	public ResponseEntity<AccessTokenResponse> changePassword(
		@AuthenticationPrincipal AuthUser authUser,
		@RequestBody UserPasswordChangeRequest request
	) {
		AuthResponse response = userService.changePassword(authUser.userId(), request);
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, refreshTokenCookies.issue(response.refreshToken()).toString())
			.body(new AccessTokenResponse(response.accessToken(), response.user()));
	}

	@DeleteMapping("/users/me")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteMe(
		@AuthenticationPrincipal AuthUser authUser,
		@RequestBody(required = false) UserDeleteRequest request
	) {
		userService.deleteMe(authUser.userId(), authUser.authTime(), request);
	}
}
