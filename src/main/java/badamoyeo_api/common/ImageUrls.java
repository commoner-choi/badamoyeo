package badamoyeo_api.common;

/** 사진 주소는 post_images.image_url, users.profile_image_url 의 varchar(500) 에 들어간다. 넘으면 DB 오류로 500 이 났다. */
public final class ImageUrls {
	public static final int MAX_LENGTH = 500;
	public static final String TOO_LONG_MESSAGE = "사진 주소가 너무 깁니다.";
	public static final String NOT_OWN_UPLOAD_MESSAGE = "바다모여에 올린 사진만 붙일 수 있습니다.";

	private ImageUrls() {
	}

	public static boolean tooLong(String imageUrl) {
		return imageUrl != null && imageUrl.trim().length() > MAX_LENGTH;
	}
}
