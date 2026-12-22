package badamoyeo_api.user.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.common.DateRange;
import badamoyeo_api.post.dto.PostListRow;
import badamoyeo_api.common.ListCursor;
import badamoyeo_api.upload.service.FileStorageService;
import badamoyeo_api.upload.service.UnusedImageCleaner;
import badamoyeo_api.common.ImageUrls;
import badamoyeo_api.auth.dto.AuthResponse;
import badamoyeo_api.auth.service.AuthService;
import badamoyeo_api.auth.service.PasswordVerifier;
import badamoyeo_api.common.PageResponse;
import badamoyeo_api.post.dto.PostListResponse;
import badamoyeo_api.post.service.PostListAssembler;
import badamoyeo_api.spot.dto.SpotCardResponse;
import badamoyeo_api.spot.dto.SpotCardRow;
import badamoyeo_api.spot.dto.ForecastTimeSlot;
import badamoyeo_api.spot.service.SpotService;
import badamoyeo_api.user.dto.UserDeleteRequest;
import badamoyeo_api.user.dto.UserPasswordChangeRequest;
import badamoyeo_api.user.dto.UserProfileResponse;
import badamoyeo_api.user.dto.UserSecurityInfo;
import badamoyeo_api.user.dto.UserUpdateRequest;
import badamoyeo_api.user.mapper.UserMapper;

@Service
public class UserService {
	/** 소셜 계정이 탈퇴하려면 이 시간 안에 로그인했어야 한다. */
	private static final Duration RECENT_LOGIN = Duration.ofMinutes(10);

	private final UserMapper userMapper;
	private final PasswordEncoder passwordEncoder;
	private final SpotService spotService;
	private final WithdrawalService withdrawalService;
	private final AuthService authService;
	private final PasswordVerifier passwordVerifier;
	private final UnusedImageCleaner unusedImageCleaner;
	private final PostListAssembler postListAssembler;
	private final FileStorageService fileStorageService;
	private final TransactionTemplate transactionTemplate;

	public UserService(UserMapper userMapper, PasswordEncoder passwordEncoder, SpotService spotService,
		WithdrawalService withdrawalService, AuthService authService, PasswordVerifier passwordVerifier,
		UnusedImageCleaner unusedImageCleaner, PostListAssembler postListAssembler, FileStorageService fileStorageService,
		TransactionTemplate transactionTemplate) {
		this.userMapper = userMapper;
		this.passwordEncoder = passwordEncoder;
		this.spotService = spotService;
		this.withdrawalService = withdrawalService;
		this.authService = authService;
		this.passwordVerifier = passwordVerifier;
		this.unusedImageCleaner = unusedImageCleaner;
		this.postListAssembler = postListAssembler;
		this.fileStorageService = fileStorageService;
		this.transactionTemplate = transactionTemplate;
	}

	public UserProfileResponse findMe(Long userId) {
		requireUser(userId);
		UserProfileResponse profile = userMapper.findProfile(userId);
		if (profile == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다.");
		}
		return profile;
	}

	public PageResponse<PostListResponse> findMyPosts(Long userId, int page, int pageSize, String cursor) {
		requireUser(userId);
		int currentPage = Math.max(page, 1);
		int size = Math.min(Math.max(pageSize, 1), 100);
		ListCursor after = ListCursor.decode(cursor);
		int offset = after == null ? PageResponse.offset(currentPage, size) : 0;
		List<PostListRow> rows = userMapper.findMyPosts(userId, after, size + 1, offset);
		return postListAssembler.page(rows, currentPage, size, userMapper.countMyPosts(userId));
	}

	public PageResponse<SpotCardResponse> findMyFavoriteSpots(
		Long userId,
		int page,
		int pageSize,
		LocalDate targetDate,
		String timeSlot
	) {
		requireUser(userId);
		int currentPage = Math.max(page, 1);
		int size = Math.min(Math.max(pageSize, 1), 100);
		LocalDate date = DateRange.orToday(targetDate);
		String normalizedTimeSlot = ForecastTimeSlot.normalize(timeSlot);
		List<SpotCardRow> rows = userMapper.findMyFavoriteSpots(
			userId,
			date,
			normalizedTimeSlot,
			size,
			PageResponse.offset(currentPage, size)
		);
		List<SpotCardResponse> items = spotService.attachForecasts(rows, date, normalizedTimeSlot);
		long totalCount = userMapper.countMyFavoriteSpots(userId, date, normalizedTimeSlot);
		return PageResponse.of(items, currentPage, size, totalCount);
	}

	@Transactional
	public UserProfileResponse updateMe(Long userId, UserUpdateRequest request) {
		requireUser(userId);
		validateNicknameUpdate(userId, request);
		UserUpdateRequest normalizedRequest = normalizeProfileUpdate(request);
		if (!hasProfileUpdate(normalizedRequest)) {
			return findMe(userId);
		}
		String before = currentProfileImageUrl(userId);
		userMapper.updateProfile(userId, normalizedRequest);
		if (normalizedRequest.profileImageUrl() != null) {
			unusedImageCleaner.deleteAfterCommit(Collections.singletonList(before));
		}
		return findMe(userId);
	}

	@Transactional
	public UserProfileResponse updateProfileImage(Long userId, String profileImageUrl) {
		requireUser(userId);
		if (isBlank(profileImageUrl)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "프로필 이미지를 선택해 주세요.");
		}
		String before = currentProfileImageUrl(userId);
		userMapper.updateProfileImage(userId, profileImageUrl);
		unusedImageCleaner.deleteAfterCommit(Collections.singletonList(before));
		return findMe(userId);
	}

	/**
	 * 로그인된 기기만 손에 넣은 사람이 비밀번호를 바꿔 계정을 가져가지 못하게 현재 비밀번호를 확인한다.
	 * 바꾼 뒤에는 다른 기기의 로그인을 끊는다. 이 요청에는 경로가 /auth 인 쿠키가 오지 않아
	 * 지금 기기의 리프레시 토큰을 골라 남길 수 없으므로, 모두 끊고 지금 기기에 새로 준다.
	 * 비밀번호 확인은 시도 횟수를 따로 커밋하므로 트랜잭션을 열기 전에 한다. 안에서 하면 커넥션을 두 개 쥔다.
	 */
	public AuthResponse changePassword(Long userId, UserPasswordChangeRequest request) {
		requireUser(userId);
		UserSecurityInfo user = requireSecurityInfo(userId);
		if (!"LOCAL".equals(user.provider())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "소셜 로그인 계정은 비밀번호를 바꿀 수 없습니다.");
		}
		if (request == null || isBlank(request.currentPassword())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 비밀번호를 입력해 주세요.");
		}
		if (isBlank(request.newPassword()) || isBlank(request.newPasswordConfirm())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 비밀번호를 입력해 주세요.");
		}
		if (!request.newPassword().equals(request.newPasswordConfirm())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 비밀번호가 서로 다릅니다.");
		}
		AuthService.validateNewPassword(request.newPassword());
		// 401 을 받으면 화면은 토큰이 만료된 줄 알고 토큰을 갱신한 뒤 다시 보낸다. 비밀번호가 틀린 것은 400 으로 구분한다.
		passwordVerifier.verify(userId, request.currentPassword(), user.password(),
			warning -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 비밀번호가 일치하지 않습니다." + warning));
		String encodedPassword = passwordEncoder.encode(request.newPassword());
		return transactionTemplate.execute(status -> {
			if (userMapper.updatePassword(userId, encodedPassword, user.password()) == 0) {
				throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 바뀌었습니다. 다시 로그인해 주세요.");
			}
			return authService.revokeAllAndIssueTokens(userId);
		});
	}

	/** 비밀번호를 확인한 뒤 트랜잭션을 연다(changePassword 와 같은 까닭). */
	public void deleteMe(Long userId, Instant authTime, UserDeleteRequest request) {
		requireUser(userId);
		UserSecurityInfo user = requireSecurityInfo(userId);
		if (!"LOCAL".equals(user.provider()) && !recentlyLoggedIn(authTime)) {
			// 소셜 계정은 확인할 비밀번호가 없다. 대신 방금 소셜 인증을 마쳤는지 본다.
			// 401 이면 화면이 토큰을 갱신해 다시 보내는데, 갱신해도 로그인 시각은 그대로라 403 으로 구분한다.
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보안을 위해 다시 로그인한 뒤 탈퇴해 주세요.");
		}
		if ("LOCAL".equals(user.provider())) {
			if (request == null || isBlank(request.password())) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호를 입력해 주세요.");
			}
			// 401 을 받으면 화면은 토큰이 만료된 줄 알고 토큰을 갱신한 뒤 다시 보낸다. 비밀번호 변경처럼 400 으로 구분한다.
			passwordVerifier.verify(userId, request.password(), user.password(),
				warning -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호가 일치하지 않습니다." + warning));
		}
		transactionTemplate.executeWithoutResult(status -> withdrawalService.withdraw(userId));
	}

	private static boolean recentlyLoggedIn(Instant authTime) {
		return authTime != null && authTime.isAfter(Instant.now().minus(RECENT_LOGIN));
	}

	private String currentProfileImageUrl(Long userId) {
		UserProfileResponse profile = userMapper.findProfile(userId);
		return profile == null ? null : profile.profileImageUrl();
	}

	private void requireUser(Long userId) {
		if (userId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}
	}

	private UserSecurityInfo requireSecurityInfo(Long userId) {
		UserSecurityInfo user = userMapper.findSecurityInfo(userId);
		if (user == null || !"ACTIVE".equals(user.status())) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다.");
		}
		return user;
	}

	private boolean hasProfileUpdate(UserUpdateRequest request) {
		return request != null
			&& ((request.nickname() != null && !request.nickname().isBlank())
				|| request.profileImageUrl() != null);
	}

	private void validateNicknameUpdate(Long userId, UserUpdateRequest request) {
		if (request == null || request.nickname() == null) {
			return;
		}
		if (request.nickname().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "닉네임을 입력해 주세요.");
		}
		String nickname = request.nickname().trim();
		if (nickname.length() > AuthService.MAX_NICKNAME_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "닉네임은 " + AuthService.MAX_NICKNAME_LENGTH + "자 이하여야 합니다.");
		}
		if (userMapper.existsNicknameOwnedByOtherUser(userId, nickname)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");
		}
	}

	private UserUpdateRequest normalizeProfileUpdate(UserUpdateRequest request) {
		if (request == null) {
			return null;
		}
		String nickname = request.nickname() == null ? null : request.nickname().trim();
		if (ImageUrls.tooLong(request.profileImageUrl())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ImageUrls.TOO_LONG_MESSAGE);
		}
		// 프로필 사진도 이 서버에 올린 것만 받는다. 소셜 로그인 사진은 가입할 때 따로 저장하고 이 경로를 지나지 않는다.
		String profileImageUrl = isBlank(request.profileImageUrl())
			? request.profileImageUrl()
			: fileStorageService.ownUploadUrl(request.profileImageUrl(), "profiles")
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, ImageUrls.NOT_OWN_UPLOAD_MESSAGE));
		return new UserUpdateRequest(nickname, profileImageUrl);
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

}
