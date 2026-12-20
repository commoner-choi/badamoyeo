package badamoyeo_api.post.dto;

import java.time.LocalDateTime;
import java.util.List;

public record PostListResponse(
	Long postId,
	Long spotId,
	String spotName,
	String region,
	String title,
	String contentPreview,
	/** 장소 화면은 글을 펼쳐 보여 주므로 본문 전체와 사진 전부를 함께 보낸다. */
	String content,
	String thumbnailUrl,
	List<String> imageUrls,
	PostWriterResponse writer,
	LocalDateTime createdAt,
	Integer commentCount,
	Integer likeCount,
	Boolean liked
) {
}
