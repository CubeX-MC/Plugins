package org.cubexmc.contract.gui;

import org.bukkit.configuration.file.YamlConfiguration;
import org.cubexmc.contract.ContractPlugin;
import org.cubexmc.contract.config.LanguageManager;
import org.cubexmc.contract.economy.EconomyService;
import org.cubexmc.contract.model.Asset;
import org.cubexmc.contract.model.Contract;
import org.cubexmc.contract.model.ContractType;
import org.cubexmc.contract.model.Participant;
import org.cubexmc.contract.model.ParticipantRole;
import org.cubexmc.contract.storage.ReputationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Presentation-level guard for the ALLIANCE player entry: the detail icon must project every
 * member's stake and signing state, the confirmation page must show the complete roster, and the
 * non-alliance preview path must keep producing exactly its previous lines.
 */
class ContractRendererAllianceTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CARA = new UUID(0, 3);

    private LanguageManager lang;
    private EconomyService economy;
    private ContractRenderer renderer;

    @BeforeEach
    void setUp() {
        ContractPlugin plugin = mock(ContractPlugin.class);
        lang = mock(LanguageManager.class);
        economy = mock(EconomyService.class);
        ReputationStore reputation = mock(ReputationStore.class);
        when(plugin.lang()).thenReturn(lang);
        when(plugin.economy()).thenReturn(economy);
        when(plugin.reputation()).thenReturn(reputation);
        org.cubexmc.contract.storage.ContractReviewStore reviews = mock(org.cubexmc.contract.storage.ContractReviewStore.class);
        when(plugin.reviews()).thenReturn(reviews);
        when(reviews.summary(any())).thenReturn(new org.cubexmc.contract.model.ReviewSummary(0, 0, 0));
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(lang.ui(anyString(), anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.term(anyString(), anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.type(any())).thenAnswer(invocation -> invocation.getArgument(0).toString());
        when(lang.role(any())).thenAnswer(invocation -> invocation.getArgument(0).toString());
        when(lang.status(any())).thenReturn("status-label");
        when(economy.format(any())).thenAnswer(invocation -> ((BigDecimal) invocation.getArgument(0)).toPlainString());
        when(reputation.snapshot(any())).thenReturn(null);
        renderer = new ContractRenderer(plugin);
    }

    private Participant member(ParticipantRole role, UUID uuid, String name, String stake) {
        return new Participant(role, uuid, name, List.of(Asset.money(new BigDecimal(stake))));
    }

    private Contract alliance(boolean signedByBob) {
        Contract contract = Contract.createAlliance(
            "alliance-1",
            member(ParticipantRole.OWNER, OWNER, "Owner", "10.00"),
            List.of(
                member(ParticipantRole.ALLY, BOB, "Bob", "20.00"),
                member(ParticipantRole.ALLY, CARA, "Cara", "30.00")
            ),
            "Mine the quarry",
            "Split the work",
            0L,
            100_000L
        );
        if (signedByBob) {
            contract.allianceAgreement(contract.allianceAgreement().accept(BOB, 10L));
        }
        return contract;
    }

    @Test
    void allianceDetailProjectsEveryMemberStakeSigningStateAndTotal() {
        Contract contract = alliance(true);

        List<String> lines = renderer.allianceDetailLines(contract);

        assertFalse(lines.isEmpty());
        verify(lang).ui(eq("detail-alliance-progress"), org.mockito.ArgumentMatchers.argThat(values ->
            "2".equals(values.get("signed")) && "3".equals(values.get("total")) && "0".equals(values.get("approved"))));
        verify(lang, times(3)).ui(eq("detail-alliance-member"), anyMap());
        verify(lang).ui(eq("detail-alliance-total"), anyMap());
        verify(lang, times(2)).term(eq("alliance-signed"), anyString());
        verify(lang, times(1)).term(eq("alliance-pending"), anyString());
        assertEquals(5, lines.size());
    }

    @Test
    void alliancePreviewShowsTheCreatorAndEveryAlliedStake() {
        AllianceDraft draft = new AllianceDraft();
        draft.title("Mine the quarry");
        draft.description("Split the work");
        draft.days(3);
        draft.creatorStake(10.0);
        draft.addAlly("Bob", 20.0);
        draft.addAlly("Cara", 30.0);
        AllianceDraft.Snapshot snapshot = draft.snapshot();

        List<String> lines = renderer.alliancePreview(snapshot, "Owner");

        assertFalse(lines.isEmpty());
        verify(lang).ui(eq("preview-alliance-roster"), anyMap());
        verify(lang, times(3)).ui(eq("preview-alliance-member"), anyMap());
        verify(lang).ui(eq("preview-alliance-total"), org.mockito.ArgumentMatchers.argThat(values ->
            "60.00".equals(values.get("value"))));
        verify(lang).ui(eq("preview-alliance-creator-escrow"), org.mockito.ArgumentMatchers.argThat(values ->
            "10.00".equals(values.get("value"))));
        verify(lang).ui(eq("preview-alliance-note"), anyMap());
    }

    @Test
    void nonAllianceContractsAndDraftsNeverTouchAlliancePresentation() {
        Contract service = Contract.createService(
            "service-1", OWNER, "Owner", "Build a wall", "Do it", new BigDecimal("100.00"),
            BigDecimal.ZERO, new BigDecimal("5.00"), 0L, 100_000L
        );

        assertTrue(renderer.allianceDetailLines(service).isEmpty());
        verify(lang, never()).ui(eq("detail-alliance-progress"), anyMap());

        CreateDraft draft = new CreateDraft(ContractType.SERVICE);
        draft.title("Build a wall");
        draft.days(2);
        draft.amount(500.0);
        List<String> preview = renderer.draftPreview(draft, null);

        assertTrue(preview.contains("preview-fee-each"));
        assertTrue(preview.contains("preview-total-money"));
        assertFalse(preview.contains("preview-alliance-roster"));
        verify(lang, never()).ui(eq("preview-alliance-roster"), anyMap());
    }
}
