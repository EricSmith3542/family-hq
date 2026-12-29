package org.familyhq.identity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Prototype only: signs anyone in as Alex or Sam, with no password. Real sign-in
 * replaces this in step 4 of the prototype. Never turn it on where real data is kept.
 */
@RestController
@ConditionalOnBooleanProperty("family-hq.made-up-people")
class MadeUpPeople implements ApplicationRunner {

	private static final List<HouseholdMember> PEOPLE = List.of(
			new HouseholdMember(UUID.fromString("00000000-0000-4000-8000-00000000000a"), "Alex"),
			new HouseholdMember(UUID.fromString("00000000-0000-4000-8000-00000000000b"), "Sam"));

	private final JdbcClient jdbc;

	private final HouseholdMembers members;

	private final Tokens tokens;

	MadeUpPeople(JdbcClient jdbc, HouseholdMembers members, Tokens tokens) {
		this.jdbc = jdbc;
		this.members = members;
		this.tokens = tokens;
	}

	@Override
	public void run(ApplicationArguments args) {
		for (HouseholdMember person : PEOPLE) {
			jdbc.sql("INSERT INTO household_member (id, name) VALUES (?, ?) ON CONFLICT DO NOTHING")
					.params(person.id(), person.name())
					.update();
		}
	}

	@PostMapping("/api/made-up-people/token")
	Map<String, String> token(@RequestParam String name) {
		HouseholdMember member = PEOPLE.stream()
				.filter(person -> person.name().equals(name))
				.findFirst()
				.flatMap(person -> members.findById(person.id()))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return Map.of("token", tokens.issue(member));
	}

}
