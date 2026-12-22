package org.cubexmc.contract.gui;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AllianceDraftTest {
    private static final double MIN = 100.0;
    private static final double MAX = 100000.0;
    private static final int MIN_DAYS = 1;
    private static final int MAX_DAYS = 7;
    private static final int MAX_DESCRIPTION = 500;

    private AllianceDraft completeDraft() {
        AllianceDraft draft = new AllianceDraft();
        draft.title("Mine the quarry");
        draft.description("Split the work evenly");
        draft.days(3);
        draft.creatorStake(100.0);
        draft.addAlly("Bob", 200.0);
        draft.addAlly("Cara", 300.0);
        return draft;
    }

    @Test
    void readyWhenRosterStakesAndDurationAreComplete() {
        AllianceDraft draft = completeDraft();

        assertNull(draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION));
        AllianceDraft.Snapshot snapshot = draft.snapshot();
        assertNotNull(snapshot);
        assertEquals(3, snapshot.memberCount());
        assertEquals(2, snapshot.getAllies().size());
        assertEquals(new BigDecimal("600.00"), snapshot.total());
        assertEquals(new BigDecimal("100.00"), snapshot.getCreatorStake());
        assertEquals(new BigDecimal("200.00"), snapshot.allyStakes().get("Bob"));
    }

    @Test
    void requiresTwoAlliesAndReportsTheRosterRule() {
        AllianceDraft draft = completeDraft();
        draft.removeAlly("Cara");

        DraftProblem problem = draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION);

        assertNotNull(problem);
        assertEquals("err-alliance-roster", problem.getKey());
    }

    @Test
    void rejectsAllyAndCreatorStakesOutsideConfiguredLimits() {
        AllianceDraft draft = completeDraft();
        draft.creatorStake(10.0);
        assertEquals("draft-amount-range", draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION).getKey());
        draft.creatorStake(100.0);

        draft.removeAlly("Cara");
        draft.addAlly("Cara", 99.99);
        DraftProblem allyProblem = draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION);
        assertNotNull(allyProblem);
        assertEquals("draft-ally-stake-range", allyProblem.getKey());
        assertEquals("Cara", allyProblem.getPlaceholders().get("name"));
        assertEquals("100", allyProblem.getPlaceholders().get("min"));
        assertEquals("100000", allyProblem.getPlaceholders().get("max"));
    }

    @Test
    void rejectsMissingFieldsAndDurationOutsideLimits() {
        AllianceDraft draft = new AllianceDraft();
        assertEquals("draft-need-title", draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION).getKey());

        draft.title("Job");
        assertEquals("draft-need-days", draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION).getKey());

        draft.days(0);
        assertEquals("draft-days-range", draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION).getKey());

        draft.days(2);
        assertEquals("draft-need-amount", draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, MAX_DESCRIPTION).getKey());
    }

    @Test
    void rejectsDescriptionOverConfiguredLength() {
        AllianceDraft draft = completeDraft();
        draft.description("x".repeat(10));

        assertEquals("err-description-too-long",
            draft.validate(MIN, MAX, MIN_DAYS, MAX_DAYS, 5).getKey());
    }

    @Test
    void fingerprintTracksEveryRosterChangeSoAStaleConfirmationFailsClosed() {
        AllianceDraft draft = completeDraft();
        String previewed = draft.fingerprint();

        assertEquals(previewed, completeDraft().fingerprint(), "same roster must fingerprint identically");
        assertNotEquals(previewed, draftWithAllyStake(250.0).fingerprint());
        draft.creatorStake(101.0);
        assertNotEquals(previewed, draft.fingerprint());
        draft.creatorStake(100.0);
        assertEquals(previewed, draft.fingerprint(), "restoring the roster restores the fingerprint");
    }

    private AllianceDraft draftWithAllyStake(double stake) {
        AllianceDraft draft = new AllianceDraft();
        draft.title("Mine the quarry");
        draft.description("Split the work evenly");
        draft.days(3);
        draft.creatorStake(100.0);
        draft.addAlly("Bob", stake);
        draft.addAlly("Cara", 300.0);
        return draft;
    }

    @Test
    void parsesAllyShorthandInBothAcceptedForms() {
        AllianceDraft.AllyEntry colon = AllianceDraft.parseAllyEntry("Bob:20.50");
        assertNotNull(colon);
        assertEquals("Bob", colon.getName());
        assertEquals(20.50, colon.getStake());

        AllianceDraft.AllyEntry spaced = AllianceDraft.parseAllyEntry("  Bob   20 ");
        assertNotNull(spaced);
        assertEquals("Bob", spaced.getName());
        assertEquals(20.0, spaced.getStake());

        assertNull(AllianceDraft.parseAllyEntry("Bob"));
        assertNull(AllianceDraft.parseAllyEntry(":20"));
        assertNull(AllianceDraft.parseAllyEntry("Bob:abc"));
        assertNull(AllianceDraft.parseAllyEntry(""));
        assertNull(AllianceDraft.parseAllyEntry(null));
    }

    @Test
    void rosterRejectsDuplicateNamesIgnoringCaseAndRemovesCaseInsensitively() {
        AllianceDraft draft = new AllianceDraft();
        assertTrue(draft.addAlly("Bob", 100.0));
        assertFalse(draft.addAlly("bob", 100.0), "duplicate ally must be rejected");
        assertFalse(draft.addAlly("  ", 100.0), "blank ally must be rejected");
        assertFalse(draft.addAlly("Cara", null), "missing stake must be rejected");
        assertEquals(1, draft.allies().size());

        assertFalse(draft.removeAlly("Cara"));
        assertTrue(draft.removeAlly("bob"));
        assertTrue(draft.allies().isEmpty());
    }

    @Test
    void snapshotIsAnImmutableCopyOfThePreviewedRoster() {
        AllianceDraft draft = completeDraft();
        AllianceDraft.Snapshot snapshot = draft.snapshot();
        assertNotNull(snapshot);
        List<AllianceDraft.Member> members = snapshot.getAllies();

        draft.addAlly("Dave", 400.0);
        draft.removeAlly("Bob");

        assertEquals(2, snapshot.getAllies().size(), "later edits must not change the captured preview");
        assertEquals("Bob", members.get(0).getName());
        assertEquals(new BigDecimal("200.00"), members.get(0).getStake());
    }
}
