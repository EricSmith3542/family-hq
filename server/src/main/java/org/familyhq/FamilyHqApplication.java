package org.familyhq;

import java.io.IOException;

import org.familyhq.identity.AccountCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FamilyHqApplication {

	public static void main(String[] args) throws IOException {
		if (args.length > 0 && args[0].equals("account")) {
			AccountCommand.run(System.getenv());
			return;
		}
		SpringApplication.run(FamilyHqApplication.class, args);
	}

}
