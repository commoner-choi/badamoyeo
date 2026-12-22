package badamoyeo_api.post.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import badamoyeo_api.common.ListCursor;
import badamoyeo_api.post.dto.PostImageRow;
import badamoyeo_api.post.dto.PostInsertCommand;
import badamoyeo_api.post.dto.PostImageOfPostRow;
import badamoyeo_api.post.dto.PostListRow;
import badamoyeo_api.post.dto.PostRow;
import badamoyeo_api.post.dto.PostUpdateRequest;

@Mapper
public interface PostMapper {
	/** 있으면 id, 없으면 null. 트랜잭션이 끝날 때까지 그 줄을 잠근다. */
	Long lockActiveSpot(@Param("spotId") Long spotId);

	void insertPost(PostInsertCommand command);

	/** 그 사이 지워졌으면 0. */
	int updatePost(@Param("postId") Long postId, @Param("request") PostUpdateRequest request);

	int deletePost(@Param("postId") Long postId);

	void incrementSpotPostCount(@Param("spotId") Long spotId);

	void decrementSpotPostCount(@Param("spotId") Long spotId);

	void insertPostImage(@Param("postId") Long postId, @Param("imageUrl") String imageUrl, @Param("sortOrder") int sortOrder);

	void deletePostImages(@Param("postId") Long postId);

	/** after 가 있으면 그보다 오래된 글만 준다(offset 은 0). */
	List<PostListRow> findSpotPosts(@Param("spotId") Long spotId, @Param("userId") Long userId,
		@Param("after") ListCursor after, @Param("limit") int limit, @Param("offset") int offset);

	long countSpotPosts(@Param("spotId") Long spotId);

	List<PostListRow> findPosts(@Param("sort") String sort, @Param("userId") Long userId,
		@Param("limit") int limit, @Param("offset") int offset);

	long countPosts();

	PostRow findPost(@Param("postId") Long postId, @Param("userId") Long userId);

	List<PostImageRow> findPostImages(@Param("postId") Long postId);

	List<PostImageOfPostRow> findImagesOfPosts(@Param("postIds") List<Long> postIds);
}
