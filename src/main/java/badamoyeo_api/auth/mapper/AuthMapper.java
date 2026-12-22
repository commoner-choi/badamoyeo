package badamoyeo_api.auth.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import badamoyeo_api.auth.dto.RefreshTokenRecord;
import badamoyeo_api.auth.dto.SignupRequest;
import badamoyeo_api.auth.dto.UserAuthInfo;
import badamoyeo_api.auth.dto.UserTokenState;
import badamoyeo_api.auth.dto.OAuthUserInfo;

@Mapper
public interface AuthMapper {
	boolean existsByEmail(@Param("email") String email);

	boolean existsByNickname(@Param("nickname") String nickname);

	void insertLocalUser(@Param("request") SignupRequest request, @Param("encodedPassword") String encodedPassword);

	void insertOAuthUser(@Param("user") OAuthUserInfo user, @Param("nickname") String nickname);

	UserAuthInfo findByEmail(@Param("email") String email);

	UserAuthInfo findById(@Param("userId") Long userId);

	UserAuthInfo findByProvider(@Param("provider") String provider, @Param("providerId") String providerId);

	/** user 를 읽은 뒤 토큰 버전이 바뀌었으면 넣지 않고 0 을 돌려준다. 시각은 모두 서버 시각으로 넣는다(DB 의 시간대를 따르지 않게). */
	int insertRefreshToken(@Param("user") UserAuthInfo user, @Param("tokenHash") String tokenHash,
		@Param("familyId") String familyId, @Param("authenticatedAt") LocalDateTime authenticatedAt,
		@Param("createdAt") LocalDateTime createdAt, @Param("expiresAt") LocalDateTime expiresAt);

	/** 이 토큰의 주인. 모르는 토큰이면 null 이다. 트랜잭션이 끝날 때까지 사용자 행을 잠근다. */
	UserAuthInfo findRefreshTokenOwnerForUpdate(@Param("tokenHash") String tokenHash);

	/** 같은 토큰으로 동시에 갱신하면 한 요청씩 차례로 본다(행 잠금). 앞 요청이 바꾼 결과를 뒤 요청이 본다. */
	RefreshTokenRecord findRefreshTokenForUpdate(@Param("tokenHash") String tokenHash);

	void markRefreshTokenRotated(@Param("id") Long id, @Param("rotatedAt") LocalDateTime rotatedAt);

	void revokeRefreshTokenFamily(@Param("familyId") String familyId);

	String findRefreshTokenFamily(@Param("tokenHash") String tokenHash);


	int deleteFinishedRefreshTokens(@Param("now") LocalDateTime now, @Param("limit") int limit);

	void revokeRefreshTokensOf(@Param("userId") Long userId);

	UserTokenState findTokenState(@Param("userId") Long userId);

	void increaseTokenVersion(@Param("userId") Long userId);

	/** 비밀번호 찾기로 새 비밀번호를 넣는다. 틀린 횟수와 잠금도 함께 푼다. */
	int resetPassword(@Param("userId") Long userId, @Param("encodedPassword") String encodedPassword);

	int reservePasswordAttempt(@Param("userId") Long userId, @Param("maxFailures") int maxFailures,
		@Param("lockMinutes") int lockMinutes);

	int findPasswordFailureCount(@Param("userId") Long userId);

	void resetPasswordFailures(@Param("userId") Long userId);

	Integer findPasswordLockMinutesLeft(@Param("userId") Long userId);
}
