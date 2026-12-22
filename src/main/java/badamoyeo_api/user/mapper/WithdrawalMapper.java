package badamoyeo_api.user.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WithdrawalMapper {
	List<String> findImageUrls(@Param("userId") Long userId);


	List<Long> findAffectedPostIds(@Param("userId") Long userId);

	List<Long> lockPosts(@Param("postIds") List<Long> postIds);

	List<Long> findAffectedSpotIds(@Param("userId") Long userId);

	List<Long> lockSpots(@Param("spotIds") List<Long> spotIds);

	Long lockUser(@Param("userId") Long userId);

	void subtractSpotPostCounts(@Param("userId") Long userId);

	void subtractPostCommentCounts(@Param("userId") Long userId);

	void subtractPostLikeCounts(@Param("userId") Long userId);

	void deleteLikes(@Param("userId") Long userId);

	void deleteFavorites(@Param("userId") Long userId);

	void deleteEmailCodes(@Param("userId") Long userId);

	void deleteRefreshTokens(@Param("userId") Long userId);

	void deletePostImages(@Param("userId") Long userId);

	void eraseComments(@Param("userId") Long userId);

	void erasePosts(@Param("userId") Long userId);

	void anonymizeUser(@Param("userId") Long userId);
}
