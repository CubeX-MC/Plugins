package org.cubexmc.contract.command;

import org.mockito.ArgumentCaptor;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.cubexmc.contract.ContractPlugin;
import org.cubexmc.contract.config.LanguageManager;
import org.cubexmc.contract.economy.EconomyService;
import org.cubexmc.contract.gui.ContractGui;
import org.cubexmc.contract.model.Asset;
import org.cubexmc.contract.model.Contract;
import org.cubexmc.contract.model.Participant;
import org.cubexmc.contract.model.ParticipantRole;
import org.cubexmc.contract.service.ContractService;
import org.cubexmc.contract.service.ServiceResult;
import org.cubexmc.contract.storage.ContractStorage;
import org.cubexmc.core.Messager;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Command-surface guard for CT-A02: permission gating, roster parsing, the one-confirmation handoff,
 * and the admin-only named breach path. It proves the command never reaches the GUI or the service
 * with a roster the player did not actually type.
 */
class ContractCommandAllianceTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CARA = new UUID(0, 3);
    private static final UUID STRANGER = new UUID(0, 9);

    private final ContractPlugin plugin = mock(ContractPlugin.class);
    private final LanguageManager lang = mock(LanguageManager.class);
    private final Messager messager = mock(Messager.class);
    private final ContractGui gui = mock(ContractGui.class);
    private final ContractStorage storage = mock(ContractStorage.class);
    private final ContractService contracts = mock(ContractService.class);
    private final EconomyService economy = mock(EconomyService.class);
    private final ContractCommand commandHandler = new ContractCommand(plugin);

    ContractCommandAllianceTest() {
        when(plugin.lang()).thenReturn(lang);
        when(plugin.messager()).thenReturn(messager);
        when(plugin.gui()).thenReturn(gui);
        when(plugin.storage()).thenReturn(storage);
        when(plugin.contracts()).thenReturn(contracts);
        when(plugin.economy()).thenReturn(economy);
        when(lang.ui(anyString(), anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.message(anyString(), anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.message(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.term(anyString(), anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(lang.type(any())).thenAnswer(invocation -> invocation.getArgument(0).toString());
        when(lang.role(any())).thenAnswer(invocation -> invocation.getArgument(0).toString());
        when(lang.status(any())).thenReturn("status-label");
        when(economy.format(any())).thenAnswer(invocation -> ((BigDecimal) invocation.getArgument(0)).toPlainString());
    }

    private Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(OWNER);
        when(player.getName()).thenReturn("Owner");
        when(player.hasPermission(anyString())).thenReturn(true);
        return player;
    }

    private OfflinePlayer offlinePlayer(UUID uuid, String name) {
        OfflinePlayer offline = mock(OfflinePlayer.class);
        when(offline.getUniqueId()).thenReturn(uuid);
        when(offline.getName()).thenReturn(name);
        when(offline.isOnline()).thenReturn(true);
        return offline;
    }

    private Contract alliance() {
        return Contract.createAlliance(
            "abc12345",
            new Participant(ParticipantRole.OWNER, OWNER, "Owner", List.of(Asset.money(new BigDecimal("10.00")))),
            List.of(
                new Participant(ParticipantRole.ALLY, BOB, "Bob", List.of(Asset.money(new BigDecimal("20.00")))),
                new Participant(ParticipantRole.ALLY, CARA, "Cara", List.of(Asset.money(new BigDecimal("30.00"))))
            ),
            "Mine the quarry",
            "Split the work",
            0L,
            100_000L
        );
    }

    private String[] args(String... values) {
        return values;
    }

    @Test
    void allianceCommandRequiresCreatePermissionAndSendsNoGuiHandoff() {
        Player player = player();
        when(player.hasPermission("contract.create")).thenReturn(false);

        commandHandler.onCommand(player, mock(Command.class), "contract",
            args("alliance", "2", "50", "--ally", "Bob:20", "--ally", "Cara:30", "Title"));

        verify(messager).send(player, "no-permission");
        verifyNoInteractions(gui);
    }

    @Test
    void allianceCommandIsPlayerOnly() {
        CommandSender console = mock(CommandSender.class);

        commandHandler.onCommand(console, mock(Command.class), "contract",
            args("alliance", "2", "50", "--ally", "Bob:20", "--ally", "Cara:30", "Title"));

        verify(messager).send(console, "player-only");
        verifyNoInteractions(gui);
    }

    @Test
    void incompleteAllianceUsageReturnsTheLocalizedSyntax() {
        Player player = player();
        Player.Spigot spigot = mock(Player.Spigot.class);
        when(player.spigot()).thenReturn(spigot);
        when(lang.command(any(), anyMap())).thenAnswer(call -> call.getArgument(0));

        commandHandler.onCommand(player, mock(Command.class), "contract", args("alliance"));

        ArgumentCaptor<BaseComponent> line = ArgumentCaptor.forClass(BaseComponent.class);
        verify(player).sendMessage("usage");
        verify(spigot).sendMessage(line.capture());
        assertEquals("help.alliance", line.getValue().toPlainText());
        verifyNoInteractions(gui);
    }

    @Test
    void malformedAllyEntryNeverReachesTheGui() {
        Player player = player();

        commandHandler.onCommand(player, mock(Command.class), "contract",
            args("alliance", "2", "50", "--ally", "Bob", "--ally", "Cara:30", "Title"));

        verify(messager).send(player, "err-alliance-ally-format");
        verifyNoInteractions(gui);
    }

    @Test
    void rosterCannotInviteTheCreatorThemselves() {
        Player player = player();
        when(player.isOnline()).thenReturn(true);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer(anyString())).thenReturn(player);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("alliance", "2", "50", "--ally", "Owner:10", "--ally", "Cara:30", "Title"));
        }

        verify(messager).send(player, "err-alliance-roster-self");
        verifyNoInteractions(gui);
    }

    @Test
    void rosterRejectsUnknownPlayersBeforeOpeningTheConfirmation() {
        Player player = player();
        OfflinePlayer ghost = mock(OfflinePlayer.class);
        when(ghost.isOnline()).thenReturn(false);
        when(ghost.hasPlayedBefore()).thenReturn(false);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer("Ghost")).thenReturn(ghost);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("alliance", "2", "50", "--ally", "Ghost:10", "--ally", "Cara:30", "Title"));
        }

        verify(messager).send(player, "err-player-not-found");
        verifyNoInteractions(gui);
    }

    @Test
    void rosterRejectsTwoTypedNamesThatResolveToTheSamePlayer() {
        Player player = player();
        OfflinePlayer bob = offlinePlayer(BOB, "Bob");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer("Bob")).thenReturn(bob);
            bukkit.when(() -> Bukkit.getOfflinePlayer("Bobby")).thenReturn(bob);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("alliance", "2", "50", "--ally", "Bob:20", "--ally", "Bobby:30", "Title"));
        }

        verify(messager).send(player, "err-alliance-duplicate-member");
        verifyNoInteractions(gui);
    }

    @Test
    void validAllianceCommandHandsTheCanonicalRosterToTheSharedConfirmation() {
        Player player = player();
        OfflinePlayer bobOffline = offlinePlayer(BOB, "Bob");
        OfflinePlayer caraOffline = offlinePlayer(CARA, "Cara");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer("Bob")).thenReturn(bobOffline);
            bukkit.when(() -> Bukkit.getOfflinePlayer("Cara")).thenReturn(caraOffline);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("alliance", "2", "50", "--ally", "Bob:20", "--ally", "Cara:30", "Mine the quarry", "|", "Split the work"));
        }

        Map<String, Double> roster = new LinkedHashMap<>();
        roster.put("Bob", 20.0);
        roster.put("Cara", 30.0);
        verify(gui).confirmAllianceCommand(player, 2, 50.0, roster, "Mine the quarry ", " Split the work");
    }

    @Test
    void adminBreachRequiresTheSettlePermission() {
        Player player = player();
        when(player.hasPermission("contract.admin.settle")).thenReturn(false);

        commandHandler.onCommand(player, mock(Command.class), "contract",
            args("admin", "breach", "abc", "Bob"));

        verify(messager).send(player, "no-permission");
        verifyNoInteractions(storage);
    }

    @Test
    void adminBreachCannotRunFromTheConsole() {
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        Contract contract = alliance();
        when(storage.findByPrefix("abc")).thenReturn(Optional.of(contract));

        commandHandler.onCommand(console, mock(Command.class), "contract",
            args("admin", "breach", "abc", "Bob"));

        verify(messager).send(console, "player-only");
        verifyNoInteractions(contracts);
    }

    @Test
    void adminBreachRejectsAPlayerWhoIsNotInTheAlliance() {
        Player player = player();
        Contract contract = alliance();
        when(storage.findByPrefix("abc")).thenReturn(Optional.of(contract));
        OfflinePlayer stranger = offlinePlayer(STRANGER, "Stranger");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer("Stranger")).thenReturn(stranger);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("admin", "breach", "abc", "Stranger"));
        }

        verify(messager).send(player, "err-alliance-breach-member");
        verify(contracts, never()).resolveAlliance(any(), any(), any());
    }

    @Test
    void adminBreachRulingsCallTheServiceWithTheNamedMemberUuid() {
        Player player = player();
        Contract contract = alliance();
        when(storage.findByPrefix("abc")).thenReturn(Optional.of(contract));
        when(contracts.resolveAlliance(player, contract, BOB)).thenReturn(ServiceResult.ok(contract, new BigDecimal("25.00")));
        OfflinePlayer bobOffline = offlinePlayer(BOB, "Bob");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer("Bob")).thenReturn(bobOffline);

            commandHandler.onCommand(player, mock(Command.class), "contract",
                args("admin", "breach", "abc", "Bob"));
        }

        verify(contracts).resolveAlliance(player, contract, BOB);
        verify(messager).send(player, "alliance-breach-success");
    }

    @Test
    void infoShowsTheSigningProgressAndEveryMembersStake() {
        Player player = player();
        Contract contract = alliance();
        when(storage.findByPrefix("abc")).thenReturn(Optional.of(contract));

        commandHandler.onCommand(player, mock(Command.class), "contract", args("info", "abc"));

        verify(messager, times(1)).send(player, "info");
        verify(messager).send(player, "info-alliance-progress");
        verify(messager, times(3)).send(player, "info-alliance-member");
        verify(messager).send(player, "info-alliance-total");
    }
}
