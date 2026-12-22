package badamoyeo_api.post.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.post.mapper.PostLikeMapper;

@Service
public class PostLikeService {
	private final PostLikeMapper postLikeMapper;

	public PostLikeService(PostLikeMapper postLikeMapper) {
		this.postLikeMapper = postLikeMapper;
	}

	@Transactional
	public void like(Long postId, Long userId) {
		lockPost(postId);
		int inserted = postLikeMapper.insertLike(postId, userId);
		if (inserted > 0) {
			postLikeMapper.incrementLikeCount(postId);
		}
	}

	@Transactional
	public void unlike(Long postId, Long userId) {
		lockPost(postId);
		int deleted = postLikeMapper.deleteLike(postId, userId);
		if (deleted > 0) {
			postLikeMapper.decrementLikeCount(postId);
		}
	}

	/** 글을 먼저 잠가 같은 글의 좋아요를 줄 세운다. 좋아요를 넣은 뒤에 잠그면 동시에 누른 사람끼리 데드락이 난다. */
	private void lockPost(Long postId) {
		if (postLikeMapper.lockActivePost(postId) == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
		}
	}
}
