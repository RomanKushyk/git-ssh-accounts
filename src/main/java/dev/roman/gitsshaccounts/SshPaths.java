package dev.roman.gitsshaccounts;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** Where the SSH config and keys live, and how IdentityFile values map to files. */
final class SshPaths {
    /** Points the plugin at another directory than ~/.ssh; for sandbox testing only. */
    static final String SSH_DIR_PROPERTY = "gitSshAccounts.sshDir";

    private SshPaths() {}

    static Path home() {
        return Path.of(System.getProperty("user.home"));
    }

    static Path sshDir() {
        String override = System.getProperty(SSH_DIR_PROPERTY);
        return override != null && !override.isBlank() ? Path.of(override) : home().resolve(".ssh");
    }

    static boolean isOverridden() {
        String override = System.getProperty(SSH_DIR_PROPERTY);
        return override != null && !override.isBlank();
    }

    static Path configFile() {
        return sshDir().resolve("config");
    }

    /** The file an IdentityFile value names: {@code ~} and {@code %d} are the home directory. */
    static Path resolve(String identityFile, Path home) {
        String v = identityFile.strip();
        if (v.equals("~") || v.equals("%d")) return home;
        if (v.startsWith("~/") || v.startsWith("~\\")) return home.resolve(v.substring(2)).normalize();
        if (v.startsWith("%d/") || v.startsWith("%d\\")) return home.resolve(v.substring(3)).normalize();
        Path p = Path.of(v);
        return (p.isAbsolute() ? p : home.resolve(p)).normalize();
    }

    /** How a key file is written into the config: {@code ~/...} under home, forward slashes everywhere. */
    static String toConfigValue(Path key, Path home) {
        Path k = key.toAbsolutePath().normalize();
        Path h = home.toAbsolutePath().normalize();
        String s = k.startsWith(h) ? "~/" + h.relativize(k) : k.toString();
        return s.replace('\\', '/');
    }

    static boolean sameFile(String a, String b, Path home) {
        if (a.isBlank() || b.isBlank()) return false;
        String x = resolve(a, home).toString(), y = resolve(b, home).toString();
        return isWindows() ? x.equalsIgnoreCase(y) : x.equals(y);
    }

    /**
     * Whether a key is referenced anywhere other than by the alias being removed: another row, a
     * non-alias part of the config, or an Include'd file. Unknown (an unreadable Include) counts as used.
     */
    static boolean keyUsedElsewhere(String key, Collection<SshAlias> otherRows, SshConfigFile config, Path sshDir, Path home) {
        for (SshAlias a : otherRows) if (sameFile(key, a.identityFile, home)) return true;
        for (String f : config.identityFilesOutsideAliases()) if (sameFile(key, f, home)) return true;
        for (String include : config.includes()) {
            List<Path> files = includedFiles(include, sshDir, home);
            if (files == null) return true;
            for (Path p : files) {
                try {
                    SshConfigFile inc = SshConfigFile.parse(Files.readAllBytes(p));
                    for (SshAlias a : inc.aliases()) if (sameFile(key, a.identityFile, home)) return true;
                    for (String f : inc.identityFilesOutsideAliases()) if (sameFile(key, f, home)) return true;
                } catch (IOException e) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Files an Include argument names (relative to ~/.ssh, glob in the file name), or null if unreadable. */
    static List<Path> includedFiles(String include, Path sshDir, Path home) {
        // Split before building a Path: '*' is not a legal path character on Windows.
        String v = include.strip().replace('\\', '/');
        int slash = v.lastIndexOf('/');
        String dirPart = slash < 0 ? "" : v.substring(0, slash);
        String glob = v.substring(slash + 1);
        if (dirPart.contains("*") || dirPart.contains("?")) return null; // wildcard directories: don't guess
        Path dir;
        if (dirPart.isEmpty()) dir = slash == 0 ? Path.of("/") : sshDir;
        else if (dirPart.startsWith("~") || dirPart.startsWith("%d") || Path.of(dirPart).isAbsolute() || slash == 0) dir = resolve(dirPart, home);
        else dir = sshDir.resolve(dirPart).normalize();
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        if (glob.contains("*") || glob.contains("?")) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, glob)) {
                for (Path p : ds) if (Files.isRegularFile(p)) out.add(p);
            } catch (IOException e) {
                return null;
            }
        } else {
            Path file = dir.resolve(glob);
            if (Files.exists(file)) {
                if (!Files.isReadable(file)) return null;
                out.add(file);
            }
        }
        return out;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }
}
