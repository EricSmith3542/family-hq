package org.familyhq;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModuleTests {

	/** Fails if one feature reaches into another's internal classes. */
	@Test
	void featuresUseOnlyEachOthersPublicClasses() {
		ApplicationModules.of(FamilyHqApplication.class).verify();
	}

}
