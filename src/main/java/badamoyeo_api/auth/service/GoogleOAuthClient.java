package badamoyeo_api.auth.service;

import java.time.Duration;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.auth.dto.OAuthUserInfo;
import badamoyeo_api.common.http.TimeoutRestClients;

@Component
public class GoogleOAuthClient {
	/** 로그인 화면에서 기다리는 요청이다. 제공자가 답하지 않으면 실패로 앱에 돌려보낸다. */
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
	private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);
	private static final String PROVIDER = "GOOGLE";
	private static final String AUTHORIZATION_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth";
	private static final String TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token";
	private static final String USERINFO_ENDPOINT = "https://www.googleapis.com/oauth2/v3/userinfo";

	private final RestClient restClient;
	private final ObjectMapper objectMapper;
	private final String clientId;
	private final String clientSecret;
	private final String redirectUri;

	public GoogleOAuthClient(
		ObjectMapper objectMapper,
		@Value("${auth.oauth.google.client-id:}") String clientId,
		@Value("${auth.oauth.google.client-secret:}") String clientSecret,
		@Value("${auth.oauth.google.redirect-uri:}") String redirectUri
	) {
		this.restClient = TimeoutRestClients.builder(CONNECT_TIMEOUT, READ_TIMEOUT).build();
		this.objectMapper = objectMapper;
		this.clientId = clientId;
		this.clientSecret = clientSecret;
		this.redirectUri = redirectUri;
	}

	public URI authorizationUri(String state) {
		validateProperties();
		return UriComponentsBuilder
			.fromUriString(AUTHORIZATION_ENDPOINT)
			.queryParam("client_id", clientId)
			.queryParam("redirect_uri", redirectUri)
			.queryParam("response_type", "code")
			.queryParam("scope", "openid email profile")
			.queryParam("state", state)
			.build()
			.encode()
			.toUri();
	}

	public OAuthUserInfo fetchUserInfo(String code) {
		validateProperties();
		if (code == null || code.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "code is required");
		}

		String accessToken = requestAccessToken(code);
		return toUserInfo(requestUserInfo(accessToken));
	}

	static OAuthUserInfo toUserInfo(JsonNode user) {
		String providerId = text(user, "sub");
		String email = text(user, "email");
		String nickname = text(user, "name");
		String profileImageUrl = text(user, "picture");

		if (providerId == null || email == null) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "invalid google user info");
		}
		if (!user.path("email_verified").asBoolean(false)) {
			// 구글이 확인하지 않은 이메일은 남의 주소일 수 있다. 그대로 저장하면 진짜 주인이 가입하지 못한다.
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "구글에서 이메일 인증을 마친 뒤 다시 로그인해 주세요.");
		}

		return new OAuthUserInfo(PROVIDER, providerId, email, nickname, profileImageUrl);
	}

	private String requestAccessToken(String code) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("client_id", clientId);
		form.add("client_secret", clientSecret);
		form.add("redirect_uri", redirectUri);
		form.add("code", code);

		String response = restClient.post()
			.uri(TOKEN_ENDPOINT)
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.body(String.class);

		JsonNode root = parseJson(response);
		String accessToken = text(root, "access_token");
		if (accessToken == null) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "failed to get google access token");
		}
		return accessToken;
	}

	private JsonNode requestUserInfo(String accessToken) {
		String response = restClient.get()
			.uri(USERINFO_ENDPOINT)
			.header("Authorization", "Bearer " + accessToken)
			.retrieve()
			.body(String.class);

		return parseJson(response);
	}

	private JsonNode parseJson(String response) {
		if (response == null || response.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "empty google oauth response");
		}
		try {
			return objectMapper.readTree(response);
		} catch (Exception exception) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "invalid google oauth response", exception);
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		if (value.isMissingNode() || value.isNull()) {
			return null;
		}
		String text = value.asText();
		return text.isBlank() ? null : text;
	}

	private void validateProperties() {
		if (clientId.isBlank() || clientSecret.isBlank() || redirectUri.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "google oauth properties are required");
		}
	}
}
