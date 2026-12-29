package org.familyhq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.RestTestClient;

@Import(TestDatabase.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HealthEndpointTests {

	@LocalServerPort
	private int port;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
	}

	@Test
	void healthReportsUp() {
		client.get().uri("/actuator/health").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.status").isEqualTo("UP");
	}

	@Test
	void databaseHealthIsReportedSeparately() {
		client.get().uri("/actuator/health/database").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.status").isEqualTo("UP");
	}

	@Test
	void otherManagementEndpointsAreNotExposed() {
		client.get().uri("/actuator/env").exchange()
				.expectStatus().isUnauthorized();
	}

	@Test
	void madeUpPeopleAreOffUnlessAskedFor() {
		client.post().uri("/api/made-up-people/token?name=Alex").exchange()
				.expectStatus().isNotFound();
	}

}
