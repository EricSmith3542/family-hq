package org.familyhq.lists;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The rules in docs/decisions/0004-keep-data-someone-still-uses.md. */
@SpringBootTest
@Import({ TestDatabase.class, TestPeople.class })
class ChangeRulesTests {

	private static final UUID ALEX_ID = TestPeople.ALEX;

	private static final UUID SAM_ID = TestPeople.SAM;

	private final Editor alex = new Editor(ALEX_ID, UUID.randomUUID());

	private final Editor alexSecondDevice = new Editor(ALEX_ID, UUID.randomUUID());

	private final Editor sam = new Editor(SAM_ID, UUID.randomUUID());

	private final UUID milk = UUID.randomUUID();

	@Autowired
	private ChangeService service;

	@Autowired
	private JdbcClient jdbc;

	/** Everyone starts having seen "Milk" at version 1. */
	@BeforeEach
	void createMilk() {
		jdbc.sql("DELETE FROM notice").update();
		save(alex, create(milk, "Milk"));
	}

	@Test
	void changesToDifferentFieldsAreCombined() {
		save(alex, rename(milk, 1, "Oat milk"));
		save(sam, tick(milk, 1, "Milk"));

		assertThat(visibleItems()).containsExactly("Oat milk [done]");
	}

	@Test
	void twoPeopleRenamingAnItemGetACopyEach() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename(milk, 1, "Oat milk"));

		assertThat(visibleItems()).containsExactlyInAnyOrder("Soy milk (Sam)", "Oat milk (Alex)");
	}

	@Test
	void theFirstToArriveKeepsTheOriginalAndTheCopyRemembersIt() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename(milk, 1, "Oat milk"));

		assertThat(titleOf(milk)).isEqualTo("Soy milk (Sam)");
		assertThat(jdbc.sql("SELECT title FROM list_item WHERE copy_of = ?").param(milk).query(String.class).list())
				.containsExactly("Oat milk (Alex)");
	}

	@Test
	void twoPeopleChoosingTheSameNameGetOneItem() {
		save(sam, rename(milk, 1, "Oat milk"));
		save(alex, rename(milk, 1, "Oat milk"));

		assertThat(visibleItems()).containsExactly("Oat milk");
	}

	@Test
	void renamingAnItemAfterSeeingTheOtherEditDoesNotMakeACopy() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename(milk, 2, "Oat milk"));

		assertThat(visibleItems()).containsExactly("Oat milk");
	}

	@Test
	void aLabelledOriginalCanBeRenamedWithoutAnotherCopy() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename(milk, 1, "Oat milk"));
		save(alex, rename(milk, versionOf(milk), "Rice milk"));

		assertThat(visibleItems()).containsExactlyInAnyOrder("Rice milk", "Oat milk (Alex)");
	}

	@Test
	void onePersonOnTwoDevicesGetsTheLastChange() {
		save(alex, rename(milk, 1, "Oat milk"));
		save(alexSecondDevice, rename(milk, 1, "Soy milk"));

		assertThat(visibleItems()).containsExactly("Soy milk");
	}

	@Test
	void sendingTheSameChangeAgainDoesNotAddAnotherCopy() {
		Change rename = rename(milk, 1, "Oat milk");
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename);
		save(alex, rename);

		assertThat(visibleItems()).hasSize(2);
	}

	@Test
	void sendingAnOldChangeAgainDoesNotUndoANewerOne() {
		Change rename = rename(milk, 1, "Oat milk");
		save(alex, rename);
		save(sam, rename(milk, 2, "Soy milk"));
		save(alex, rename);

		assertThat(visibleItems()).containsExactly("Soy milk");
	}

	@Test
	void moreOfflineChangesFollowTheFirstOneToItsCopy() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, rename(milk, 1, "Oat milk"), rename(milk, 1, "Rice milk"), tick(milk, 1, "Rice milk"));

		assertThat(visibleItems()).containsExactlyInAnyOrder("Soy milk (Sam)", "Rice milk [done]");
	}

	@Test
	void aLongTitleIsShortenedToFitTheName() {
		save(sam, rename(milk, 1, "s".repeat(500)));
		save(alex, rename(milk, 1, "a".repeat(500)));

		assertThat(visibleItems()).hasSize(2).allSatisfy(title -> assertThat(title).hasSize(500))
				.anySatisfy(title -> assertThat(title).endsWith("a (Alex)"))
				.anySatisfy(title -> assertThat(title).endsWith("s (Sam)"));
	}

	@Test
	void anItemNobodyElseChangedIsDeleted() {
		save(alex, delete(milk, 1));

		assertThat(visibleItems()).isEmpty();
		assertThat(noticesFor(ALEX_ID)).isEmpty();
	}

	@Test
	void anEditIsKeptWhenTheDeletionArrivesFirst() {
		save(alex, delete(milk, 1));
		save(sam, rename(milk, 1, "Soy milk"));

		assertThat(visibleItems()).containsExactly("Soy milk");
		assertThat(noticesFor(ALEX_ID)).containsExactly("KEPT Soy milk Sam");
	}

	@Test
	void anEditIsKeptWhenTheDeletionArrivesLast() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, delete(milk, 1));

		assertThat(visibleItems()).containsExactly("Soy milk");
		assertThat(noticesFor(ALEX_ID)).containsExactly("KEPT Soy milk Sam");
	}

	@Test
	void tickingAnItemOffCountsAsUsingIt() {
		save(sam, tick(milk, 1, "Milk"));
		save(alex, delete(milk, 1));

		assertThat(visibleItems()).containsExactly("Milk [done]");
	}

	@Test
	void anEditOnTheSamePersonsOtherDeviceIsAlsoKeptInEitherOrder() {
		save(alex, delete(milk, 1));
		save(alexSecondDevice, rename(milk, 1, "Oat milk"));
		assertThat(visibleItems()).containsExactly("Oat milk");

		UUID eggs = UUID.randomUUID();
		save(alex, create(eggs, "Eggs"));
		save(alexSecondDevice, rename(eggs, 1, "Six eggs"));
		save(alex, delete(eggs, 1));
		assertThat(titleOf(eggs)).isEqualTo("Six eggs");
	}

	@Test
	void editingThenDeletingOnOneDeviceDeletes() {
		save(alex, rename(milk, 1, "Oat milk"), delete(milk, 1));

		assertThat(visibleItems()).isEmpty();
		assertThat(noticesFor(ALEX_ID)).isEmpty();
	}

	@Test
	void aKeptItemCanBeDeletedAgain() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, delete(milk, 1));
		save(alex, delete(milk, versionOf(milk)));

		assertThat(visibleItems()).isEmpty();
	}

	@Test
	void anEditToAPermanentlyRemovedItemBringsTheWholeItemBack() {
		jdbc.sql("DELETE FROM list_item WHERE id = ?").param(milk).update();

		save(sam, tick(milk, 1, "Milk"));

		assertThat(titleOf(milk)).isEqualTo("Milk");
		assertThat(visibleItems()).containsExactly("Milk [done]");
	}

	@Test
	void deletingAPermanentlyRemovedItemDoesNothing() {
		jdbc.sql("DELETE FROM list_item WHERE id = ?").param(milk).update();

		save(sam, delete(milk, 1));

		assertThat(visibleItems()).isEmpty();
	}

	@Test
	void everyoneElseIsToldAboutADeletion() {
		save(alex, delete(milk, 1));

		assertThat(noticesFor(SAM_ID)).containsExactly("DELETED Milk Alex");
		assertThat(noticesFor(ALEX_ID)).isEmpty();
	}

	@Test
	void aRefusedDeletionIsNotAnnounced() {
		save(sam, rename(milk, 1, "Soy milk"));
		save(alex, delete(milk, 1));

		assertThat(noticesFor(SAM_ID)).isEmpty();
	}

	@Test
	void keepingADeletedItemBringsItBackAndTellsTheDeleter() {
		save(alex, tick(milk, 1, "Milk"), delete(milk, 1));
		save(sam, restore(milk, 3, "Milk", true));

		assertThat(visibleItems()).containsExactly("Milk [done]");
		assertThat(noticesFor(SAM_ID)).isEmpty();
		assertThat(noticesFor(ALEX_ID)).containsExactly("KEPT Milk Sam");
	}

	@Test
	void aLateDeletionDoesNotRemoveAnItemSomeoneChoseToKeep() {
		save(alex, delete(milk, 1));
		save(sam, restore(milk, 2, "Milk", false));
		save(alexSecondDevice, delete(milk, 1));

		assertThat(visibleItems()).containsExactly("Milk");
	}

	@Test
	void aKeptItemCanBeRenamedWithoutMakingACopy() {
		save(alex, delete(milk, 1));
		save(sam, restore(milk, 2, "Milk", false));
		save(alexSecondDevice, rename(milk, 1, "Oat milk"));

		assertThat(visibleItems()).containsExactly("Oat milk");
	}

	@Test
	void keepingAnItemThatIsAlreadyBackChangesNothing() {
		save(alex, delete(milk, 1));
		save(sam, rename(milk, 1, "Soy milk"));
		save(sam, restore(milk, 2, "Milk", false));

		assertThat(visibleItems()).containsExactly("Soy milk");
	}

	@Test
	void editingADeletedItemWithdrawsTheMessageAboutIt() {
		save(alex, delete(milk, 1));
		save(sam, tick(milk, 1, "Milk"));

		assertThat(noticesFor(SAM_ID)).isEmpty();
	}

	@Test
	void aPermanentlyRemovedItemCanStillBeKept() {
		save(alex, delete(milk, 1));
		jdbc.sql("DELETE FROM list_item WHERE id = ?").param(milk).update();
		save(sam, restore(milk, 2, "Milk", true));

		assertThat(visibleItems()).containsExactly("Milk [done]");
		assertThat(noticesFor(SAM_ID)).isEmpty();
	}

	@Test
	void aChangeThatCannotBeSavedIsReportedAndDoesNotBlockOthers() {
		save(alex, rename(milk, 1, " "), rename(milk, 1, "bad\0title"), tick(milk, 1, "Milk"));

		assertThat(visibleItems()).containsExactly("Milk [done]");
		assertThat(noticesFor(ALEX_ID)).hasSize(2).allMatch(notice -> notice.startsWith("REJECTED"));
	}

	@Test
	void devicesSavingAtTheSameMomentLoseNothing() throws Exception {
		for (int round = 0; round < 20; round++) {
			UUID item = UUID.randomUUID();
			save(alex, create(item, "Bread"));
			CountDownLatch start = new CountDownLatch(1);
			try (var devices = Executors.newFixedThreadPool(3)) {
				List<Future<?>> saves = List.of(
						devices.submit(() -> saveAfter(start, alex, rename(item, 1, "Rye"))),
						devices.submit(() -> saveAfter(start, sam, rename(item, 1, "Naan"))),
						devices.submit(() -> saveAfter(start, alexSecondDevice, tick(item, 1, "Bread"))));
				start.countDown();
				for (Future<?> save : saves) {
					save.get();
				}
			}
			assertThat(jdbc.sql("SELECT title FROM list_item WHERE id = ? OR copy_of = ?").params(item, item)
					.query(String.class).list()).containsExactlyInAnyOrder("Rye (Alex)", "Naan (Sam)");
			assertThat(jdbc.sql("SELECT count(*) FROM list_item WHERE done AND (id = ? OR copy_of = ?)")
					.params(item, item).query(Integer.class).single()).isPositive();
		}
	}

	@Test
	void aNewItemIsSharedUnlessMarkedPrivate() {
		UUID gift = createPrivate("Gift");

		assertThat(privateTo(milk)).isEmpty();
		assertThat(privateTo(gift)).contains(ALEX_ID);
	}

	@Test
	void nobodyElseCanChangeDeleteRestoreOrShareAPrivateItem() {
		UUID gift = createPrivate("Gift");

		save(sam, rename(gift, 1, "Seen"));
		save(sam, delete(gift, 1));
		save(sam, share(gift, 1, "Gift"));
		assertThat(titleOf(gift)).isEqualTo("Gift");
		assertThat(privateTo(gift)).contains(ALEX_ID);

		save(alex, delete(gift, 1));
		save(sam, restore(gift, 2, "Gift", false));
		assertThat(isDeleted(gift)).isTrue();
		assertThat(noticesFor(SAM_ID)).hasSize(4)
				.allSatisfy(notice -> assertThat(notice).startsWith("REJECTED").doesNotContain("Gift"));
	}

	@Test
	void nobodyIsToldThatAPrivateItemWasDeleted() {
		save(alex, delete(createPrivate("Gift"), 1));

		assertThat(noticesFor(SAM_ID)).isEmpty();
	}

	@Test
	void anItemBroughtBackFromADevicesCopyStaysPrivate() {
		UUID gift = UUID.randomUUID();
		save(alex, new Change(UUID.randomUUID(), Change.Type.EDIT, gift, 3, "Gift", null, null, null,
				new Change.FullItem("Gift", false, true)));

		assertThat(privateTo(gift)).contains(ALEX_ID);
	}

	@Test
	void theOwnerCanShareAPrivateItem() {
		UUID gift = createPrivate("Gift");
		save(alex, share(gift, 1, "Gift"));
		assertThat(privateTo(gift)).isEmpty();

		save(sam, rename(gift, versionOf(gift), "Present"));
		assertThat(titleOf(gift)).isEqualTo("Present");
	}

	@Test
	void sharingCountsAsUsingAnItem() {
		UUID gift = createPrivate("Gift");
		save(alex, share(gift, 1, "Gift"));
		save(alexSecondDevice, delete(gift, 1));

		assertThat(isDeleted(gift)).isFalse();
	}

	@Test
	void anItemRemembersWhoAddedItAndWhoChangedItLast() {
		save(sam, tick(milk, 1, "Milk"));

		assertThat(jdbc.sql("SELECT added_by FROM list_item WHERE id = ?").param(milk).query(UUID.class).single())
				.isEqualTo(ALEX_ID);
		assertThat(jdbc.sql("SELECT changed_by FROM list_item WHERE id = ? AND changed_at > now() - interval '1 minute'")
				.param(milk).query(UUID.class).single()).isEqualTo(SAM_ID);
	}

	private UUID createPrivate(String title) {
		UUID item = UUID.randomUUID();
		save(alex, new Change(UUID.randomUUID(), Change.Type.CREATE, item, 0, title, false, true, null, null));
		return item;
	}

	private static Change share(UUID item, int seenVersion, String title) {
		return new Change(UUID.randomUUID(), Change.Type.EDIT, item, seenVersion, null, null, null, true,
				new Change.FullItem(title, false, false));
	}

	private Optional<UUID> privateTo(UUID item) {
		return jdbc.sql("SELECT private_to FROM list_item WHERE id = ? AND private_to IS NOT NULL").param(item)
				.query(UUID.class).optional();
	}

	private boolean isDeleted(UUID item) {
		return jdbc.sql("SELECT deleted_at IS NOT NULL FROM list_item WHERE id = ?").param(item).query(Boolean.class)
				.single();
	}

	private Void saveAfter(CountDownLatch start, Editor editor, Change change) throws InterruptedException {
		start.await();
		save(editor, change);
		return null;
	}

	private void save(Editor editor, Change... changes) {
		service.save(Arrays.asList(changes), editor);
	}

	private static Change create(UUID item, String title) {
		return new Change(UUID.randomUUID(), Change.Type.CREATE, item, 0, title, false, false, null, null);
	}

	private static Change rename(UUID item, int seenVersion, String title) {
		return new Change(UUID.randomUUID(), Change.Type.EDIT, item, seenVersion, title, null, null, null,
				new Change.FullItem(title, false, false));
	}

	private static Change tick(UUID item, int seenVersion, String currentTitle) {
		return new Change(UUID.randomUUID(), Change.Type.EDIT, item, seenVersion, null, true, null, null,
				new Change.FullItem(currentTitle, true, false));
	}

	private static Change delete(UUID item, int seenVersion) {
		return new Change(UUID.randomUUID(), Change.Type.DELETE, item, seenVersion, null, null, null, null, null);
	}

	private static Change restore(UUID item, int seenVersion, String title, boolean done) {
		return new Change(UUID.randomUUID(), Change.Type.RESTORE, item, seenVersion, null, null, null, null,
				new Change.FullItem(title, done, false));
	}

	/** Milk and any copies of it, leaving out deleted ones. */
	private List<String> visibleItems() {
		return jdbc.sql("""
				SELECT title || CASE WHEN done THEN ' [done]' ELSE '' END FROM list_item
				WHERE (id = ? OR copy_of = ?) AND deleted_at IS NULL
				""").params(milk, milk).query(String.class).list();
	}

	private String titleOf(UUID item) {
		return jdbc.sql("SELECT title FROM list_item WHERE id = ? AND deleted_at IS NULL").param(item)
				.query(String.class).single();
	}

	private int versionOf(UUID item) {
		return jdbc.sql("SELECT version FROM list_item WHERE id = ?").param(item).query(Integer.class).single();
	}

	private List<String> noticesFor(UUID member) {
		return jdbc.sql("SELECT concat_ws(' ', kind, item_title, other_name) FROM notice "
				+ "WHERE member_id = ? AND dismissed_at IS NULL")
				.param(member).query(String.class).list();
	}

}
