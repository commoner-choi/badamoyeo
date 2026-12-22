package badamoyeo_api.user.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import badamoyeo_api.upload.service.UnusedImageCleaner;
import badamoyeo_api.user.mapper.WithdrawalMapper;

/**
 * 탈퇴한 사용자의 개인정보와 쓴 내용을 지운다.
 * 글과 댓글은 다른 사람의 댓글과 답글이 가리키고 있어 행은 남기고 내용만 비운다.
 */
@Service
public class WithdrawalService {
	private final WithdrawalMapper withdrawalMapper;
	private final UnusedImageCleaner unusedImageCleaner;

	public WithdrawalService(WithdrawalMapper withdrawalMapper, UnusedImageCleaner unusedImageCleaner) {
		this.withdrawalMapper = withdrawalMapper;
		this.unusedImageCleaner = unusedImageCleaner;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void withdraw(Long userId) {
		lockAffectedRows(userId);
		List<String> imageUrls = withdrawalMapper.findImageUrls(userId);

		// 남은 글과 장소에 보이는 개수를 먼저 맞춘다. 아래에서 지우고 나면 셀 수 없다.
		withdrawalMapper.subtractSpotPostCounts(userId);
		withdrawalMapper.subtractPostCommentCounts(userId);
		withdrawalMapper.subtractPostLikeCounts(userId);

		withdrawalMapper.deleteLikes(userId);
		withdrawalMapper.deleteFavorites(userId);
		withdrawalMapper.deleteRefreshTokens(userId);
		withdrawalMapper.deleteEmailCodes(userId);
		withdrawalMapper.deletePostImages(userId);
		withdrawalMapper.eraseComments(userId);
		withdrawalMapper.erasePosts(userId);
		withdrawalMapper.anonymizeUser(userId);

		// 다른 사람도 쓰는 사진은 남기고, DB 변경이 확정된 뒤에 지운다.
		unusedImageCleaner.deleteAfterCommit(imageUrls);
	}

	/**
	 * 바꿀 행을 글 -> 장소 -> 사용자 순서로 먼저 잠근다. 글 삭제, 댓글, 좋아요, 토큰 갱신도 이 순서를 따른다.
	 * 문장마다 되는 대로 잠그면, 같은 글에 반응을 남긴 사람들이 함께 탈퇴할 때 서로의 행을 기다려 데드락이 난다.
	 */
	private void lockAffectedRows(Long userId) {
		List<Long> postIds = withdrawalMapper.findAffectedPostIds(userId);
		if (!postIds.isEmpty()) {
			withdrawalMapper.lockPosts(postIds);
		}
		List<Long> spotIds = withdrawalMapper.findAffectedSpotIds(userId);
		if (!spotIds.isEmpty()) {
			withdrawalMapper.lockSpots(spotIds);
		}
		withdrawalMapper.lockUser(userId);
	}
}
