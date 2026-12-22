package org.cubexmc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class CubexCommandSuggestionsTest {
    @Test
    void emptyPaperArgumentsReturnAllRootCandidates() {
        assertEquals(
                List.of("game", "help"),
                CubexCommandSuggestions.root(new String[0], List.of("game", "help")));
    }

    @Test
    void onePartialArgumentFiltersCaseInsensitively() {
        assertEquals(
                List.of("game"),
                CubexCommandSuggestions.root(new String[] {"GA"}, List.of("game", "help")));
    }

    @Test
    void deeperArgumentsRemainOwnedByThePluginRouter() {
        assertNull(CubexCommandSuggestions.root(new String[] {"game", ""}, List.of("game", "help")));
    }

    @Test
    void closestFindsSwappedMissingAndUnfinishedWords() {
        List<String> commands = List.of("help", "delete", "reload", "list");
        assertEquals(List.of("help"), CubexCommandSuggestions.closest("hlep", commands));
        assertEquals(List.of("delete"), CubexCommandSuggestions.closest("delte", commands));
        assertEquals(List.of("reload"), CubexCommandSuggestions.closest("REL", commands));
    }

    @Test
    void closestRefusesFarFetchedGuesses() {
        List<String> commands = List.of("help", "delete", "on");
        assertEquals(List.of(), CubexCommandSuggestions.closest("zzzz", commands));
        assertEquals(List.of(), CubexCommandSuggestions.closest("", commands));
        assertEquals(List.of(), CubexCommandSuggestions.closest("Steve", commands));
    }

    @Test
    void closestReturnsBestMatchFirst() {
        assertEquals(List.of("lock"), CubexCommandSuggestions.closest("lokc", List.of("unlock", "lock")));
    }
}
