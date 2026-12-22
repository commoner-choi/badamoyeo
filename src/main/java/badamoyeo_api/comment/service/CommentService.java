package badamoyeo_api.comment.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.comment.dto.CommentCreateCommand;
import badamoyeo_api.comment.dto.CommentCreateRequest;
import badamoyeo_api.comment.dto.CommentResponse;
import badamoyeo_api.comment.dto.CommentRow;
import badamoyeo_api.comment.dto.CommentUpdateRequest;
import badamoyeo_api.comment.dto.CommentWriterResponse;
import badamoyeo_api.comment.mapper.CommentMapper;

@Service
public class CommentService {
	private static final int MAX_CONTENT_LENGTH = 1000;
	private static final String DELETED_CONTENT = "삭제된 댓글입니다.";

	private final CommentMapper commentMapper;

	public CommentService(CommentMapper commentMapper) {
		this.commentMapper = commentMapper;
	}

	public List<CommentResponse> findComments(Long postId) {
		if (!commentMapper.existsActivePost(postId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
		}

		List<CommentRow> rows = commentMapper.findCommentsByPost(postId);
		Map<Long, MutableComment> comments = new LinkedHashMap<>();
		for (CommentRow row : rows) {
			comments.put(row.commentId(), new MutableComment(row));
		}

		List<MutableComment> roots = new ArrayList<>();
		for (MutableComment comment : comments.values()) {
			Long parentCommentId = comment.row.parentCommentId();
			if (parentCommentId == null || !comments.containsKey(parentCommentId)) {
				roots.add(comment);
				continue;
			}
			comments.get(parentCommentId).children.add(comment);
		}

		return roots.stream()
			.map(this::toResponse)
			.toList();
	}

	@Transactional
	public CommentResponse createComment(Long postId, Long userId, CommentCreateRequest request) {
		validateContent(request == null ? null : request.content());
		if (commentMapper.lockActivePost(postId) == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
		}

		Long parentCommentId = request.parentCommentId();
		if (parentCommentId != null) {
			CommentRow parent = commentMapper.findComment(parentCommentId);
			if (parent == null || !"ACTIVE".equals(parent.status()) || !parent.postId().equals(postId)) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "답글을 달 댓글을 찾을 수 없습니다.");
			}
			if (parent.parentCommentId() != null) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "답글에는 다시 답글을 달 수 없습니다.");
			}
		}

		CommentCreateCommand command = new CommentCreateCommand(postId, userId, parentCommentId, request.content().trim());
		commentMapper.insertComment(command);
		commentMapper.incrementPostCommentCount(postId);
		return toResponse(new MutableComment(requireComment(command.getId())));
	}

	@Transactional
	public CommentResponse updateComment(Long commentId, Long userId, CommentUpdateRequest request) {
		validateContent(request == null ? null : request.content());
		CommentRow comment = requireActiveComment(commentId);
		requireWriter(comment, userId);

		commentMapper.updateComment(commentId, request.content().trim());
		CommentRow updated = requireComment(commentId);
		return toResponse(new MutableComment(updated));
	}

	@Transactional
	public void deleteComment(Long commentId, Long userId) {
		CommentRow comment = requireActiveComment(commentId);
		requireWriter(comment, userId);
		// 답글 쓰기처럼 글을 먼저 잠근다. 댓글부터 잠그면, 글을 잡고 이 댓글을 기다리는 답글과 서로 기다려 데드락이 난다.
		commentMapper.lockActivePost(comment.postId());
		// 두 번 누른 삭제가 동시에 오면 둘 다 위의 확인을 지난다. 실제로 지운 요청만 댓글 수를 깎는다.
		if (commentMapper.deleteComment(commentId) == 0) {
			return;
		}
		commentMapper.decrementPostCommentCount(comment.postId());
	}

	private CommentRow requireComment(Long commentId) {
		CommentRow comment = commentMapper.findComment(commentId);
		if (comment == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "댓글을 찾을 수 없습니다.");
		}
		return comment;
	}

	private CommentRow requireActiveComment(Long commentId) {
		CommentRow comment = requireComment(commentId);
		if (!"ACTIVE".equals(comment.status())) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "댓글을 찾을 수 없습니다.");
		}
		return comment;
	}

	private void requireWriter(CommentRow comment, Long userId) {
		if (!comment.writerId().equals(userId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "작성자만 수정하거나 삭제할 수 있습니다.");
		}
	}

	private void validateContent(String content) {
		if (content == null || content.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "댓글을 입력해 주세요.");
		}
		if (content.trim().length() > MAX_CONTENT_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "댓글은 " + MAX_CONTENT_LENGTH + "자 이하여야 합니다.");
		}
	}

	private CommentResponse toResponse(MutableComment comment) {
		CommentRow row = comment.row;
		boolean deleted = "DELETED".equals(row.status());
		return new CommentResponse(
			row.commentId(),
			row.parentCommentId(),
			deleted ? DELETED_CONTENT : row.content(),
			row.status(),
			deleted ? null : new CommentWriterResponse(row.writerId(), row.writerNickname(), row.writerProfileImageUrl()),
			row.createdAt(),
			row.updatedAt(),
			comment.children.stream().map(this::toResponse).toList()
		);
	}

	private static class MutableComment {
		private final CommentRow row;
		private final List<MutableComment> children = new ArrayList<>();

		private MutableComment(CommentRow row) {
			this.row = row;
		}
	}
}
