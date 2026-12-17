package badamoyeo_api.user.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WithdrawalMapper {
	List<String> findImageUrls(@Param("userId") Long userId);

	boolean isImageInUse(@Param("storedPath") String storedPath);

	void subtractSpotPostCounts(@Param("userId") Long userId);

	void subtractPostCommentCounts(@Param("userId") Long userId);

	void subtractPostLikeCounts(@Param("userId") Long userId);

	void deleteLikes(@Param("userId") Long userId);

	void deleteFavorites(@Param("userId") Long userId);

	void deleteRefreshTokens(@Param("userId") Long userId);

	void deletePostImages(@Param("userId") Long userId);

	void eraseComments(@Param("userId") Long userId);

	void erasePosts(@Param("userId") Long userId);

	void anonymizeUser(@Param("userId") Long userId);
}
