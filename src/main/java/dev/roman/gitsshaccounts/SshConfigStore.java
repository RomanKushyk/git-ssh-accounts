package dev.roman.gitsshaccounts;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

/** Reads and writes ~/.ssh/config, guarding against changes made outside the plugin in between. */
final class SshConfigStore {
    /** A snapshot: the bytes as read, and the parsed file or why it couldn't be parsed. */
    record Snapshot(Path path, byte[] bytes, @Nullable SshConfigFile config, @Nullable String error) {
        List<SshAlias> aliases() { return config == null ? List.of() : config.aliases(); }
    }

    private SshConfigStore() {}

    static Snapshot read() {
        Path path = SshPaths.configFile();
        if (!Files.exists(path)) return new Snapshot(path, new byte[0], SshConfigFile.empty(), null);
        try {
            byte[] bytes = Files.readAllBytes(path);
            return new Snapshot(path, bytes, SshConfigFile.parse(bytes), null);
        } catch (CharacterCodingException e) {
            return new Snapshot(path, null, null, path + " is not UTF-8 text, so it is shown read-only.");
        } catch (IOException e) {
            return new Snapshot(path, null, null, "Cannot read " + path + ": " + e.getMessage());
        }
    }

    /** Aliases for menus and hints, without failing: an unreadable file has none. */
    static List<SshAlias> aliases() {
        return read().aliases();
    }

    /** Saves an editor's unsaved changes to the config first, so they aren't silently lost. */
    static void saveOpenDocument(Path path) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(path);
            if (vf == null) return;
            FileDocumentManager fdm = FileDocumentManager.getInstance();
            Document doc = fdm.getCachedDocument(vf);
            if (doc != null && fdm.isDocumentUnsaved(doc)) fdm.saveDocument(doc);
        });
    }

    /**
     * Writes {@code updated} if the file on disk still holds {@code expected}. Keeps the previous file as
     * config.bak and rewrites the config in place, so its owner-only permissions stay as they are.
     */
    static void write(Path path, byte[] expected, byte[] updated) throws IOException {
        byte[] current = Files.exists(path) ? Files.readAllBytes(path) : new byte[0];
        if (!Arrays.equals(current, expected)) {
            throw new IOException(path + " changed outside the settings. Reopen the settings to see the new content.");
        }
        if (Arrays.equals(current, updated)) return;
        if (Files.exists(path)) {
            Files.write(path.resolveSibling(path.getFileName() + ".bak"), current);
        } else {
            Files.createDirectories(path.getParent());
        }
        Files.write(path, updated, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(path);
        if (vf != null) vf.refresh(true, false);
    }
}
