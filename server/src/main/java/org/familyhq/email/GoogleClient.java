package org.familyhq.email;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/** Asks Google for permission to read someone's Gmail, and uses it. */
@Component
@EnableConfigurationProperties(GoogleSettings.class)
class GoogleClient {

	private static final Logger log = LoggerFactory.getLogger(GoogleClient.class);

	static final String READ_ONLY = "https://www.googleapis.com/auth/gmail.readonly";

	/** Has to be stated. Otherwise the fields are sent as separate parts, like files. */
	private static final MediaType FORM = MediaType.APPLICATION_FORM_URLENCODED;

	private final GoogleSettings settings;

	private final RestClient http;

	GoogleClient(GoogleSettings settings) {
		this.settings = settings;
		JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
		requests.setReadTimeout(Duration.ofSeconds(30));
		this.http = RestClient.builder().requestFactory(requests).build();
	}

	/** The page where the person says yes or no. */
	String signInUrl(String redirectUri, String state) {
		return UriComponentsBuilder.fromUriString(settings.signInUrl())
				.queryParam("client_id", "{client}")
				.queryParam("redirect_uri", "{redirect}")
				.queryParam("response_type", "code")
				.queryParam("scope", "{scope}")
				.queryParam("state", "{state}")
				// Together, these always give us permission that lasts.
				.queryParam("access_type", "offline")
				.queryParam("prompt", "consent")
				.encode()
				.buildAndExpand(settings.clientId(), redirectUri, READ_ONLY, state)
				.toUriString();
	}

	record Permission(@JsonProperty("access_token") String accessToken,
			@JsonProperty("refresh_token") String refreshToken, String scope) {

		/** People can untick permissions on Google's page. */
		boolean lastsAndCanReadEmail() {
			return refreshToken != null && scope != null && Set.of(scope.split(" ")).contains(READ_ONLY);
		}

	}

	Permission exchange(String code, String redirectUri) {
		return requestToken("authorization_code", "code", code, "redirect_uri", redirectUri);
	}

	/** Gets a token that lasts about an hour. */
	String accessToken(String refreshToken) {
		return requestToken("refresh_token", "refresh_token", refreshToken).accessToken();
	}

	private Permission requestToken(String grantType, String... fields) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("client_id", settings.clientId());
		form.add("client_secret", settings.clientSecret());
		form.add("grant_type", grantType);
		for (int i = 0; i < fields.length; i += 2) {
			form.add(fields[i], fields[i + 1]);
		}
		try {
			return http.post().uri(settings.tokenUrl()).contentType(FORM).body(form).retrieve().body(Permission.class);
		}
		catch (HttpClientErrorException.BadRequest ex) {
			// Google's answer for permission that has expired or been taken away.
			throw new MailboxException(ex.getResponseBodyAsString().contains("invalid_grant"), ex);
		}
		catch (RestClientException ex) {
			throw new MailboxException(false, ex);
		}
	}

	void revoke(String refreshToken) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("token", refreshToken);
		http.post().uri(settings.revokeUrl()).contentType(FORM).body(form).retrieve().toBodilessEntity();
	}

	/** Reads from Gmail. The path may contain {placeholders}, filled in from values. */
	<T> T get(String accessToken, String path, Class<T> type, Object... values) {
		try {
			return http.get()
					.uri(settings.gmailUrl() + path, values)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
					.retrieve()
					.body(type);
		}
		catch (RestClientResponseException ex) {
			// 403 usually means that the Gmail API is not turned on in the Google project.
			log.warn("Gmail answered {}", ex.getStatusCode().value());
			throw new MailboxException(false, ex);
		}
		catch (RestClientException ex) {
			throw new MailboxException(false, ex);
		}
	}

}
