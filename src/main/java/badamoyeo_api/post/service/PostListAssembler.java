package badamoyeo_api.post.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import badamoyeo_api.common.PageResponse;
import badamoyeo_api.common.ListCursor;
import badamoyeo_api.post.dto.PostImageOfPostRow;
import badamoyeo_api.post.dto.PostListResponse;
import badamoyeo_api.post.dto.PostListRow;
import badamoyeo_api.post.dto.PostWriterResponse;
import badamoyeo_api.post.mapper.PostMapper;

/**
 * 장소 글, 전체 글, 내 글 목록이 같은 모양으로 응답하도록 만든다.
 * 사진은 페이지의 글 id 로 한 번에 읽어 글마다 쿼리가 나가지 않게 한다.
 */
@Component
public class PostListAssembler {
	private final PostMapper postMapper;

	public PostListAssembler(PostMapper postMapper) {
		this.postMapper = postMapper;
	}

	public List<PostListResponse> assemble(List<PostListRow> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		List<Long> postIds = rows.stream().map(PostListRow::postId).toList();
		// 쿼리가 글·순서대로 정렬해 오므로 groupingBy 의 목록도 그 순서를 지킨다.
		Map<Long, List<String>> imagesByPost = postMapper.findImagesOfPosts(postIds).stream()
			.collect(Collectors.groupingBy(PostImageOfPostRow::postId,
				Collectors.mapping(PostImageOfPostRow::imageUrl, Collectors.toList())));
		return rows.stream()
			.map(row -> toResponse(row, imagesByPost.getOrDefault(row.postId(), List.of())))
			.toList();
	}

	/**
	 * 최신순 목록 한 쪽. rows 는 size 보다 하나 더 읽어 온 것이다. 하나가 더 있으면 다음이 있고,
	 * 이 쪽의 마지막 글이 다음을 이어 받을 위치가 된다.
	 */
	public PageResponse<PostListResponse> page(List<PostListRow> rows, int page, int size, long totalCount) {
		boolean hasNext = rows.size() > size;
		List<PostListRow> shown = hasNext ? rows.subList(0, size) : rows;
		ListCursor next = null;
		if (hasNext) {
			PostListRow last = shown.get(shown.size() - 1);
			next = new ListCursor(last.createdAt(), last.postId());
		}
		return PageResponse.of(assemble(shown), page, size, totalCount, next);
	}

	private PostListResponse toResponse(PostListRow post, List<String> imageUrls) {
		return new PostListResponse(
			post.postId(),
			post.spotId(),
			post.spotName(),
			post.region(),
			post.title(),
			post.contentPreview(),
			post.content(),
			post.thumbnailUrl(),
			imageUrls,
			new PostWriterResponse(post.writerId(), post.writerNickname(), post.writerProfileImageUrl()),
			post.createdAt(),
			post.commentCount(),
			post.likeCount(),
			post.liked()
		);
	}
}
