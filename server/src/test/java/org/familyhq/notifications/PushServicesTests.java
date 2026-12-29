package org.familyhq.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PushServicesTests {

	private final PushServices services = new PushServices();

	@ParameterizedTest
	@ValueSource(strings = { "https://fcm.googleapis.com/fcm/send/abc", "https://web.push.apple.com/abc",
			"https://updates.push.services.mozilla.com/wpush/v2/abc", "https://wns2-by3p.notify.windows.com/w/?token=a" })
	void allowsKnownPushServices(String endpoint) {
		assertThat(services.isAllowed(URI.create(endpoint))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://fcm.googleapis.com/abc", "https://127.0.0.1/abc", "https://database:5432/",
			"https://fcm.googleapis.com.example.com/abc", "https://evilpush.apple.com/abc",
			"https://fcm.googleapis.com@127.0.0.1/abc", "https://fcm.googleapis.com:8080/abc", "file:///etc/passwd",
			"/abc" })
	void refusesEverythingElse(String endpoint) {
		assertThat(services.isAllowed(URI.create(endpoint))).isFalse();
	}

}
