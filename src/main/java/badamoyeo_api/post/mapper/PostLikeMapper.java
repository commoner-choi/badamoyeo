package badamoyeo_api.post.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PostLikeMapper {
	/** 있으면 id, 없으면 null. 트랜잭션이 끝날 때까지 그 줄을 잠근다. */
	Long lockActivePost(@Param("postId") Long postId);

	int insertLike(@Param("postId") Long postId, @Param("userId") Long userId);

	int deleteLike(@Param("postId") Long postId, @Param("userId") Long userId);

	void incrementLikeCount(@Param("postId") Long postId);

	void decrementLikeCount(@Param("postId") Long postId);
}
