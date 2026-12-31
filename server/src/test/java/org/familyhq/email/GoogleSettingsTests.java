package org.familyhq.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class GoogleSettingsTests {

	@Test
	void theAppsAddressIsNeededOnlyWhenGoogleIsSetUp() {
		assertThat(settings("", "/gmail-connected").isSetUp()).isFalse();
		assertThat(settings("client", "http://localhost:8003/gmail-connected").isSetUp()).isTrue();
		assertThatIllegalArgumentException().isThrownBy(() -> settings("client", "/gmail-connected"))
				.withMessageContaining("family-hq.address");
	}

	private static GoogleSettings settings(String clientId, String redirectUri) {
		return new GoogleSettings(clientId, "secret", "00".repeat(32), redirectUri, "", "", "", "");
	}

}
