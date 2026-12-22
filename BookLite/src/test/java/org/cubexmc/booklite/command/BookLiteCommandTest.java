package org.cubexmc.booklite.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.cubexmc.booklite.BookLitePlugin;
import org.cubexmc.booklite.lang.LanguageManager;
import org.cubexmc.booklite.model.BookRecord;
import org.cubexmc.booklite.service.BookCodec;
import org.cubexmc.booklite.service.BookRestorer;
import org.cubexmc.booklite.service.BookService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BookLiteCommandTest {
    private final BookLitePlugin plugin = mock(BookLitePlugin.class);
    private final BookService books = mock(BookService.class);
    private final LanguageManager lang = mock(LanguageManager.class);
    private final Command command = mock(Command.class);
    private BookLiteCommand executor;

    @BeforeEach
    void setUp() {
        when(lang.msg(anyString())).thenAnswer(call -> call.getArgument(0));
        when(lang.msg(anyString(), anyMap())).thenAnswer(call -> call.getArgument(0));
        executor = new BookLiteCommand(plugin, books, mock(BookCodec.class), mock(BookRestorer.class), lang);
    }

    @Test
    void rootCompletionHidesCommandsTheSenderCannotRun() {
        CommandSender sender = sender("booklite.convert");
        assertEquals(List.of("help", "convert"), executor.onTabComplete(sender, command, "bl", new String[] {""}));
        assertEquals(List.of(), executor.onTabComplete(sender, command, "bl", new String[] {"purge", ""}));
    }

    @Test
    void missingArgumentShowsOnlyThatCommand() {
        CommandSender sender = sender("booklite.admin.info", "booklite.convert");
        assertTrue(executor.onCommand(sender, command, "bl", new String[] {"info"}));
        verify(sender).sendMessage("commands.usage");
        verify(sender).sendMessage("commands.help_info");
        verify(sender, never()).sendMessage("commands.help_convert");
    }

    @Test
    void deleteNeedsAnExplicitConfirmation() throws Exception {
        BookRecord record = mock(BookRecord.class);
        when(record.id()).thenReturn("abcdef123456");
        when(record.shortId()).thenReturn("abcdef");
        when(record.title()).thenReturn("Title");
        when(record.author()).thenReturn("Author");
        when(books.resolve("abcdef")).thenReturn(BookService.Resolution.found(record));
        CommandSender sender = sender("booklite.admin.delete");

        executor.onCommand(sender, command, "bl", new String[] {"delete", "abcdef"});
        verify(books, never()).delete(anyString());
        verify(sender).sendMessage("admin.delete_confirm");

        executor.onCommand(sender, command, "bl", new String[] {"delete", "abcdef", "confirm"});
        verify(books).delete("abcdef123456");
    }

    @Test
    void readingAnUnknownIdReportsItWithoutOpeningABook() throws Exception {
        when(books.resolve("nope")).thenReturn(BookService.Resolution.notFound());
        Player player = mock(Player.class);
        when(player.hasPermission("booklite.admin.read")).thenReturn(true);

        executor.onCommand(player, command, "bl", new String[] {"read", "nope"});

        verify(player, never()).openBook(any(org.bukkit.inventory.ItemStack.class));
        verify(lang).send(eq(player), eq("commands.book_not_found"), anyMap());
    }

    private static CommandSender sender(String... permissions) {
        CommandSender sender = mock(CommandSender.class);
        for (String permission : permissions) when(sender.hasPermission(permission)).thenReturn(true);
        return sender;
    }
}
