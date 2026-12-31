package org.familyhq.identity;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates an account or replaces a forgotten password. Run on the server computer, next
 * to the running server. See README.md. Deliberately not possible from the web app.
 */
public final class AccountCommand {

	private AccountCommand() {
	}

	public static void run(Map<String, String> environment) throws IOException {
		DriverManagerDataSource database = new DriverManagerDataSource(environment.get("SPRING_DATASOURCE_URL"),
				environment.get("SPRING_DATASOURCE_USERNAME"), environment.get("SPRING_DATASOURCE_PASSWORD"));
		Accounts accounts = new Accounts(JdbcClient.create(database));
		Prompt prompt = Prompt.open();

		System.out.println("People so far: " + String.join(", ", accounts.names()));
		String name = prompt.ask("Name: ");
		System.out.println(accounts.find(name)
				.map(person -> "New password for " + person.name() + ". This signs out all of their devices.")
				.orElse("Creating a new account."));
		String password = prompt.askSecretly("Password: ");
		String problem = Accounts.problemWith(name, password);
		if (problem == null && !password.equals(prompt.askSecretly("Same password again: "))) {
			problem = "The passwords are different.";
		}
		if (problem != null) {
			System.err.println(problem + " Nothing was changed.");
			System.exit(1);
		}

		new TransactionTemplate(new JdbcTransactionManager(database))
				.executeWithoutResult(status -> accounts.setPassword(name, password));
		System.out.println("Done. " + name.strip() + " can now sign in.");
	}

	/** Hides passwords when a person is typing. Scripts can send them as lines instead. */
	private record Prompt(Console console, BufferedReader lines) {

		static Prompt open() {
			Console console = System.console();
			return console != null && console.isTerminal() ? new Prompt(console, null)
					: new Prompt(null, new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)));
		}

		String ask(String question) throws IOException {
			return orStop(console != null ? console.readLine(question) : lines.readLine());
		}

		String askSecretly(String question) throws IOException {
			if (console == null) {
				return orStop(lines.readLine());
			}
			char[] typed = console.readPassword(question);
			return orStop(typed == null ? null : new String(typed));
		}

		private static String orStop(String answer) throws IOException {
			if (answer == null) {
				throw new IOException("Stopped before the end. Nothing was changed.");
			}
			return answer;
		}

	}

}
