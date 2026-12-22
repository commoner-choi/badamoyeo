package badamoyeo_api.post.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.post.dto.PostListRow;
import badamoyeo_api.common.ListCursor;
import badamoyeo_api.upload.service.FileStorageService;
import badamoyeo_api.upload.service.UnusedImageCleaner;
import badamoyeo_api.common.ImageUrls;
import badamoyeo_api.common.PageResponse;
import badamoyeo_api.post.dto.PostCreateRequest;
import badamoyeo_api.post.dto.PostCreateResponse;
import badamoyeo_api.post.dto.PostDetailResponse;
import badamoyeo_api.post.dto.PostImageRow;
import badamoyeo_api.post.dto.PostInsertCommand;
import badamoyeo_api.post.dto.PostListResponse;
import badamoyeo_api.post.dto.PostRow;
import badamoyeo_api.post.dto.PostUpdateRequest;
import badamoyeo_api.post.dto.PostWriterResponse;
import badamoyeo_api.post.mapper.PostMapper;

@Service
public class PostService {
	private static final int MAX_CONTENT_LENGTH = 2000;

	private final PostMapper postMapper;
	private final UnusedImageCleaner unusedImageCleaner;
	private final PostListAssembler postListAssembler;
	private final FileStorageService fileStorageService;
	private final int maxImageCount;

	public PostService(
		PostMapper postMapper,
		UnusedImageCleaner unusedImageCleaner,
		PostListAssembler postListAssembler,
		FileStorageService fileStorageService,
		@Value("${app.post.max-image-count:5}") int maxImageCount
	) {
		this.postMapper = postMapper;
		this.unusedImageCleaner = unusedImageCleaner;
		this.postListAssembler = postListAssembler;
		this.fileStorageService = fileStorageService;
		this.maxImageCount = maxImageCount;
	}

	/** cursor 가 있으면 page 대신 그 위치 다음부터 준다. 한 개 더 읽어 다음이 있는지 안다. */
	public PageResponse<PostListResponse> findSpotPosts(Long spotId, int page, int pageSize, String cursor, Long userId) {
		int currentPage = Math.max(page, 1);
		int size = Math.min(Math.max(pageSize, 1), 100);
		ListCursor after = ListCursor.decode(cursor);
		int offset = after == null ? PageResponse.offset(currentPage, size) : 0;
		List<PostListRow> rows = postMapper.findSpotPosts(spotId, userId, after, size + 1, offset);
		return postListAssembler.page(rows, currentPage, size, postMapper.countSpotPosts(spotId));
	}

	public PageResponse<PostListResponse> findPosts(String sort, int page, int pageSize, Long userId) {
		String normalizedSort = normalizeSort(sort);
		int currentPage = Math.max(page, 1);
		int size = Math.min(Math.max(pageSize, 1), 100);
		List<PostListResponse> items = postListAssembler.assemble(
			postMapper.findPosts(normalizedSort, userId, size, PageResponse.offset(currentPage, size)));
		long totalCount = postMapper.countPosts();
		return PageResponse.of(items, currentPage, size, totalCount);
	}

	@Transactional
	public PostCreateResponse createPost(Long spotId, Long userId, PostCreateRequest request) {
		requireUser(userId);
		validatePostRequest(request);
		PostCreateRequest normalized = normalizeCreateRequest(request);
		PostCreateRequest normalizedRequest = new PostCreateRequest(normalized.title(), normalized.content(), ownImageUrls(normalized.imageUrls()));
		if (postMapper.lockActiveSpot(spotId) == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "장소를 찾을 수 없습니다.");
		}

		PostInsertCommand command = new PostInsertCommand(spotId, userId, normalizedRequest.title(), normalizedRequest.content());
		postMapper.insertPost(command);
		replaceImages(command.getId(), normalizedRequest.imageUrls());
		postMapper.incrementSpotPostCount(spotId);
		return new PostCreateResponse(command.getId());
	}

	public PostDetailResponse findPostDetail(Long postId, Long userId) {
		PostRow post = findActivePost(postId, userId);
		return toDetail(post);
	}

	@Transactional
	public PostDetailResponse updatePost(Long postId, Long userId, PostUpdateRequest request) {
		requireUser(userId);
		validatePostRequest(request);
		PostUpdateRequest normalized = normalizeUpdateRequest(request);
		PostUpdateRequest normalizedRequest = new PostUpdateRequest(normalized.title(), normalized.content(), ownImageUrls(normalized.imageUrls()));
		PostRow post = findActivePost(postId, userId);
		requireWriter(post, userId);

		// 위에서 확인한 뒤 지워졌을 수 있다. 이어 가면 지운 글에 사진이 다시 붙어, 쓰이는 사진으로 보고 파일을 지우지 않는다.
		if (postMapper.updatePost(postId, normalizedRequest) == 0) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
		}
		// 사진 목록을 보내지 않은 수정은 사진을 그대로 둔다. 전에는 사진이 모두 지워졌다.
		if (normalizedRequest.imageUrls() != null) {
			List<String> before = imageUrlsOf(postId);
			replaceImages(postId, normalizedRequest.imageUrls());
			unusedImageCleaner.deleteAfterCommit(before);
		}
		return findPostDetail(postId, userId);
	}

	@Transactional
	public void deletePost(Long postId, Long userId) {
		requireUser(userId);
		PostRow post = findActivePost(postId, userId);
		requireWriter(post, userId);

		// 두 번 누른 삭제가 동시에 오면 둘 다 위의 확인을 지난다. 실제로 지운 요청만 글 수를 깎는다.
		if (postMapper.deletePost(postId) == 0) {
			return;
		}
		List<String> imageUrls = imageUrlsOf(postId);
		postMapper.deletePostImages(postId);
		postMapper.decrementSpotPostCount(post.spotId());
		unusedImageCleaner.deleteAfterCommit(imageUrls);
	}

	private PostRow findActivePost(Long postId, Long userId) {
		PostRow post = postMapper.findPost(postId, userId);
		if (post == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
		}
		return post;
	}

	private List<String> imageUrlsOf(Long postId) {
		return postMapper.findPostImages(postId).stream()
			.map(PostImageRow::imageUrl)
			.toList();
	}

	private PostDetailResponse toDetail(PostRow post) {
		List<String> imageUrls = imageUrlsOf(post.postId());
		return new PostDetailResponse(
			post.postId(),
			post.spotId(),
			post.spotName(),
			post.region(),
			post.title(),
			post.content(),
			imageUrls,
			new PostWriterResponse(post.writerId(), post.writerNickname(), post.writerProfileImageUrl()),
			post.createdAt(),
			post.updatedAt(),
			post.commentCount(),
			post.likeCount(),
			post.liked()
		);
	}


	private String normalizeSort(String sort) {
		if (sort == null || sort.isBlank()) {
			return "latest";
		}
		String normalizedSort = sort.trim().toLowerCase();
		if (!List.of("latest", "popular").contains(normalizedSort)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 정렬입니다.");
		}
		return normalizedSort;
	}

	private void replaceImages(Long postId, List<String> imageUrls) {
		if (imageUrls == null) {
			return;
		}
		postMapper.deletePostImages(postId);

		for (int i = 0; i < imageUrls.size(); i++) {
			String imageUrl = imageUrls.get(i);
			if (imageUrl != null && !imageUrl.isBlank()) {
				postMapper.insertPostImage(postId, imageUrl.trim(), i);
			}
		}
	}

	/**
	 * 장 수와 길이를 확인하고, 이 서버에 올린 글 사진만 남겨 한 가지 주소 모양으로 바꾼다. 빈 주소는 버린다.
	 * null 은 그대로 둔다(수정에서 null 은 사진을 바꾸지 않는다는 뜻이다).
	 */
	private List<String> ownImageUrls(List<String> imageUrls) {
		validateImageUrls(imageUrls);
		if (imageUrls == null) {
			return null;
		}
		return imageUrls.stream()
			.filter(imageUrl -> imageUrl != null && !imageUrl.isBlank())
			.map(imageUrl -> fileStorageService.ownUploadUrl(imageUrl, "posts")
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, ImageUrls.NOT_OWN_UPLOAD_MESSAGE)))
			.toList();
	}

	private void validateImageUrls(List<String> imageUrls) {
		if (imageUrls == null) {
			return;
		}
		long validImageCount = imageUrls.stream()
			.filter(imageUrl -> imageUrl != null && !imageUrl.isBlank())
			.count();
		if (validImageCount > maxImageCount) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사진은 " + maxImageCount + "장까지 올릴 수 있습니다.");
		}
		if (imageUrls.stream().anyMatch(ImageUrls::tooLong)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ImageUrls.TOO_LONG_MESSAGE);
		}
	}

	private void validatePostRequest(PostCreateRequest request) {
		if (request == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 내용이 비어 있습니다.");
		}
		validatePost(request.title(), request.content());
	}

	private void validatePostRequest(PostUpdateRequest request) {
		if (request == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 내용이 비어 있습니다.");
		}
		validatePost(request.title(), request.content());
	}

	private void validatePost(String title, String content) {
		if (title == null || title.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목을 입력해 주세요.");
		}
		if (title.trim().length() > 200) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목은 200자 이하여야 합니다.");
		}
		if (content == null || content.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "내용을 입력해 주세요.");
		}
		if (content.trim().length() > MAX_CONTENT_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "내용은 " + MAX_CONTENT_LENGTH + "자 이하여야 합니다.");
		}
	}

	private PostCreateRequest normalizeCreateRequest(PostCreateRequest request) {
		return new PostCreateRequest(request.title().trim(), request.content().trim(), request.imageUrls());
	}

	private PostUpdateRequest normalizeUpdateRequest(PostUpdateRequest request) {
		return new PostUpdateRequest(request.title().trim(), request.content().trim(), request.imageUrls());
	}

	private void requireWriter(PostRow post, Long userId) {
		if (!post.writerId().equals(userId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "작성자만 수정하거나 삭제할 수 있습니다.");
		}
	}

	private void requireUser(Long userId) {
		if (userId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}
	}
}
