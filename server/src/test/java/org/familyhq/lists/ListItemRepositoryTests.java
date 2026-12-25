package org.familyhq.lists;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.familyhq.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.context.annotation.Import;

@DataJdbcTest
@Import(TestDatabase.class)
class ListItemRepositoryTests {

	@Autowired
	private ListItemRepository items;

	@Test
	void savesAnItemUsingTheIdTheDeviceChose() {
		UUID id = UUID.randomUUID();

		items.save(ListItem.create(id, "Milk"));

		ListItem saved = items.findById(id).orElseThrow();
		assertThat(saved.title()).isEqualTo("Milk");
		assertThat(saved.done()).isFalse();
		assertThat(saved.deletedAt()).isNull();
	}

	@Test
	void databaseRejectsABlankTitle() {
		assertThatThrownBy(() -> items.save(ListItem.create(UUID.randomUUID(), "  ")))
				.hasStackTraceContaining("list_item_title_check");
	}

}
