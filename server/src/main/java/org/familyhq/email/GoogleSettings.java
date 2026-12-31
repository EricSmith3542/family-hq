package org.familyhq.email;

import java.util.HexFormat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How to reach Google.
 *
 * @param clientId identifies the household's own Google Cloud project. Blank if none
 * @param tokenKey 64 hex digits, used to encrypt permissions before saving them
 * @param redirectUri where Google sends people back to. Comes only from this server's own
 * settings, so that no request can send the answer somewhere else
 */
@ConfigurationProperties("family-hq.google")
record GoogleSettings(@DefaultValue("") String clientId, @DefaultValue("") String clientSecret,
		@DefaultValue("") String tokenKey, String redirectUri, String signInUrl, String tokenUrl, String revokeUrl, String gmailUrl) {

	private static final int KEY_BYTES = 32;

	GoogleSettings {
		if (!clientId.isBlank() && (clientSecret.isBlank() || HexFormat.of().parseHex(tokenKey).length != KEY_BYTES)) {
			throw new IllegalArgumentException(
					"Connecting Gmail also needs a client secret, and a token key of 64 hex digits");
		}
		if (!clientId.isBlank() && !redirectUri.matches("https?://[^/]+/.*")) {
			throw new IllegalArgumentException("Connecting Gmail also needs family-hq.address, where people open the app");
		}
	}

	boolean isSetUp() {
		return !clientId.isBlank();
	}

	/** Leaves out the secrets, in case this is ever logged. */
	@Override
	public String toString() {
		return "GoogleSettings[isSetUp=" + isSetUp() + "]";
	}

}
