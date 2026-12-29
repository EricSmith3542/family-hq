package org.familyhq;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FamilyHqApplication {

	public static void main(String[] args) {
		SpringApplication.run(FamilyHqApplication.class, args);
	}

}
