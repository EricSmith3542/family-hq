package org.familyhq.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Sends to a stand-in push service, then reads the message as the device would. */
@SpringBootTest(properties = { "family-hq.push.check-every=1h",
		"family-hq.reminders.check-every=1h" })
@Import({ TestDatabase.class, TestPeople.class })
class PushSenderTests {

	private static final UUID ALEX = TestPeople.ALEX;

	private static final UUID SAM = TestPeople.SAM;

	private static final byte[] AUTH = "0123456789abcdef".getBytes();

	private record Received(String path, Headers headers, byte[] body) {
	}

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private volatile int answer = 201;

	private HttpServer pushService;

	private KeyPair deviceKeys;

	@MockitoBean
	private PushServices services;

	@Autowired
	private Notifications notifications;

	@Autowired
	private PushSender sender;

	@Autowired
	private PushKey key;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void startPushService() throws Exception {
		when(services.isAllowed(any())).thenReturn(true);
		jdbc.sql("DELETE FROM push_subscription").update();
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(new ECGenParameterSpec("secp256r1"));
		deviceKeys = generator.generateKeyPair();
		pushService = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		pushService.createContext("/", exchange -> {
			received.add(new Received(exchange.getRequestURI().getPath(), exchange.getRequestHeaders(),
					exchange.getRequestBody().readAllBytes()));
			exchange.sendResponseHeaders(answer, -1);
			exchange.close();
		});
		pushService.start();
	}

	@AfterEach
	void stopPushService() {
		pushService.stop(0);
	}

	@Test
	void onlyTheRightPersonsDevicesGetANotificationTheyCanRead() throws Exception {
		addDevice(ALEX, "/alex-phone");
		addDevice(ALEX, "/alex-laptop");
		addDevice(SAM, "/sam-phone");

		notifications.notify(ALEX, new Notification("Take out the bins", "Tap", "tag-1", "/?reminder=1"));
		sender.sendWaiting();

		assertThat(received).extracting(Received::path).containsExactlyInAnyOrder("/alex-phone", "/alex-laptop");
		assertThat(received).allSatisfy(message -> {
			assertThat(new String(message.body())).doesNotContain("bins");
			assertThat(DeviceDecryption.decrypt(message.body(), deviceKeys, AUTH)).isEqualTo(
					"{\"title\":\"Take out the bins\",\"body\":\"Tap\",\"tag\":\"tag-1\",\"url\":\"/?reminder=1\"}");
			assertThat(message.headers().getFirst("Urgency")).isEqualTo("high");
			assertThat(Long.parseLong(message.headers().getFirst("TTL"))).isBetween(86_000L, 86_400L);
		});
		assertThat(waiting()).isZero();
	}

	@Test
	void provesWhoSentIt() throws Exception {
		addDevice(ALEX, "/alex-phone");
		notifications.notify(ALEX, new Notification("Hi", "", "t", "/"));
		sender.sendWaiting();

		String header = received.getFirst().headers().getFirst("Authorization");
		assertThat(header).startsWith("vapid t=").endsWith(", k=" + key.publicKey());
		SignedJWT token = SignedJWT.parse(header.substring("vapid t=".length(), header.indexOf(',')));
		byte[] publicKey = java.util.Base64.getUrlDecoder().decode(key.publicKey());
		assertThat(token.verify(new ECDSAVerifier(WebPushEncryption.decodePoint(publicKey)))).isTrue();
		assertThat(token.getJWTClaimsSet().getAudience()).containsExactly(address(""));
	}

	@Test
	void triesAgainLaterWhenThePushServiceHasAProblem() {
		addDevice(ALEX, "/alex-phone");
		notifications.notify(ALEX, new Notification("Hi", "", "t", "/"));
		answer = 503;
		sender.sendWaiting();
		sender.sendWaiting();
		assertThat(received).as("does not hammer the service").hasSize(1);

		answer = 201;
		jdbc.sql("UPDATE push_message SET next_attempt_at = now()").update();
		sender.sendWaiting();
		assertThat(received).hasSize(2);
		assertThat(waiting()).isZero();
	}

	@Test
	void forgetsADeviceThatTurnedNotificationsOff() {
		addDevice(ALEX, "/alex-phone");
		notifications.notify(ALEX, new Notification("Hi", "", "t", "/"));
		answer = 410;
		sender.sendWaiting();

		assertThat(jdbc.sql("SELECT count(*) FROM push_subscription").query(Integer.class).single()).isZero();
		assertThat(waiting()).isZero();
	}

	@Test
	void dropsNotificationsThatAreOutOfDate() {
		addDevice(ALEX, "/alex-phone");
		notifications.notify(ALEX, new Notification("Hi", "", "t", "/"));
		jdbc.sql("UPDATE push_message SET expires_at = now()").update();
		sender.sendWaiting();

		assertThat(received).isEmpty();
		assertThat(waiting()).isZero();
	}

	@Test
	void oneDeviceWithAProblemDoesNotStopTheOthers() {
		addDevice(ALEX, "/broken");
		jdbc.sql("UPDATE push_subscription SET device_key = '\\x01'").update();
		addDevice(ALEX, "/alex-phone");
		notifications.notify(ALEX, new Notification("Hi", "", "t", "/"));
		sender.sendWaiting();

		assertThat(received).extracting(Received::path).containsExactly("/alex-phone");
	}

	private void addDevice(UUID member, String path) {
		UUID device = UUID.randomUUID();
		jdbc.sql("INSERT INTO device (id, member_id, name, key_hash) VALUES (?, ?, 'x', uuid_send(gen_random_uuid()))")
				.params(device, member).update();
		jdbc.sql("""
				INSERT INTO push_subscription (id, member_id, device_id, endpoint, device_key, auth)
				VALUES (?, ?, ?, ?, ?, ?)
				""")
				.params(UUID.randomUUID(), member, device, address(path),
						WebPushEncryption.encodePoint((ECPublicKey) deviceKeys.getPublic()), AUTH)
				.update();
	}

	private String address(String path) {
		return "http://127.0.0.1:" + pushService.getAddress().getPort() + path;
	}

	private int waiting() {
		return jdbc.sql("SELECT count(*) FROM push_message").query(Integer.class).single();
	}

}
