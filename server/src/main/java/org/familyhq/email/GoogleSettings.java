package org.familyhq.email;

import java.util.HexFormat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How to reach Google.
 *
 * @param clientId identifies the household's own Google Cloud project. Blank if none
 * @param tokenKey 64 hex digits, used to encrypt permissions before saving them
 */
@ConfigurationProperties("family-hq.google")
record GoogleSettings(@DefaultValue("") String clientId, @DefaultValue("") String clientSecret,
		@DefaultValue("") String tokenKey, String signInUrl, String tokenUrl, String revokeUrl, String gmailUrl) {

	private static final int KEY_BYTES = 32;

	GoogleSettings {
		if (!clientId.isBlank() && (clientSecret.isBlank() || HexFormat.of().parseHex(tokenKey).length != KEY_BYTES)) {
			throw new IllegalArgumentException(
					"Connecting Gmail also needs a client secret, and a token key of 64 hex digits");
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
