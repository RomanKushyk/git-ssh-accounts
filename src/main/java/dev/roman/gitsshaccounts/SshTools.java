package dev.roman.gitsshaccounts;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.configurations.PathEnvironmentVariableUtil;
import com.intellij.execution.process.CapturingProcessHandler;
import com.intellij.execution.process.ProcessOutput;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.util.execution.ParametersListUtil;
import git4idea.config.GitExecutableManager;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs ssh and ssh-keygen. Uses the ssh Git uses ({@code GIT_SSH_COMMAND}, {@code GIT_SSH},
 * {@code core.sshCommand}, then the ssh bundled next to Git for Windows) so a test connection behaves
 * like a real clone: Windows OpenSSH and Git's ssh use different agents. Call off the EDT.
 */
final class SshTools {
    private static final int TEST_TIMEOUT_MS = 20_000;
    private static final int KEYGEN_TIMEOUT_MS = 30_000;

    private SshTools() {}

    /** The ssh command as a program plus leading arguments. */
    static List<String> sshCommand(@Nullable Project project) {
        String git = gitExecutable(project);
        String env = System.getenv("GIT_SSH_COMMAND");
        if (env != null && !env.isBlank()) return resolveBareSsh(ParametersListUtil.parse(env), git);
        String gitSsh = System.getenv("GIT_SSH");
        if (gitSsh != null && !gitSsh.isBlank()) return List.of(gitSsh);
        if (git != null) {
            ProcessOutput out = run(new GeneralCommandLine(git, "config", "--get", "core.sshCommand"), 10_000);
            String cmd = out == null ? "" : out.getStdout().strip();
            if (!cmd.isEmpty()) return resolveBareSsh(ParametersListUtil.parse(cmd), git);
            Path bundled = besideGit(git, "ssh");
            if (bundled != null) return List.of(bundled.toString());
        }
        return List.of(findTool("ssh", project));
    }

    /** A bare "ssh" in GIT_SSH_COMMAND is found on Git's own PATH, where Git for Windows puts its usr/bin first. */
    private static List<String> resolveBareSsh(List<String> argv, @Nullable String git) {
        if (argv.isEmpty() || git == null || !argv.get(0).matches("(?i)ssh(\\.exe)?")) return argv;
        Path bundled = besideGit(git, "ssh");
        if (bundled == null) return argv;
        List<String> out = new ArrayList<>(argv);
        out.set(0, bundled.toString());
        return out;
    }

    /** ssh-keygen from the same OpenSSH as {@link #sshCommand}, when that is a plain file. */
    static String keygen(@Nullable Project project) {
        List<String> ssh = sshCommand(project);
        Path sshPath = Path.of(ssh.get(0));
        if (sshPath.isAbsolute() && sshPath.getParent() != null) {
            Path k = sshPath.getParent().resolve(SystemInfo.isWindows ? "ssh-keygen.exe" : "ssh-keygen");
            if (Files.isRegularFile(k)) return k.toString();
        }
        return findTool("ssh-keygen", project);
    }

    private static @Nullable String gitExecutable(@Nullable Project project) {
        try {
            String git = GitExecutableManager.getInstance().getPathToGit(project);
            return git.isBlank() ? null : git;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Git for Windows keeps OpenSSH in usr/bin beside cmd/, bin/ or mingw64/bin/. */
    private static @Nullable Path besideGit(String git, String tool) {
        if (!SystemInfo.isWindows) return null;
        Path p = Path.of(git).toAbsolutePath().getParent();
        for (int i = 0; i < 3 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("usr").resolve("bin").resolve(tool + ".exe");
            if (Files.isRegularFile(candidate)) return candidate;
        }
        return null;
    }

    private static String findTool(String tool, @Nullable Project project) {
        String git = gitExecutable(project);
        if (git != null) {
            Path bundled = besideGit(git, tool);
            if (bundled != null) return bundled.toString();
        }
        String path = PathEnvironmentVariableUtil.getPathVariableValue();
        if (path != null) {
            List<String> exts = SystemInfo.isWindows ? PathEnvironmentVariableUtil.getWindowsExecutableFileExtensions() : List.of("");
            for (String dir : PathEnvironmentVariableUtil.getPathDirs(path)) {
                for (String ext : exts) {
                    File f = new File(dir, tool + ext.toLowerCase());
                    if (f.isFile() && f.canExecute()) return f.getPath();
                }
            }
        }
        if (SystemInfo.isWindows) {
            Path win = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", "OpenSSH", tool + ".exe");
            if (Files.isRegularFile(win)) return win.toString();
        }
        return tool;
    }

    /** Creates an ed25519 key pair; refuses to overwrite (ssh-keygen would block on its prompt). */
    static void generateKey(Path key, String comment, String passphrase, @Nullable Project project) throws ExecutionException {
        Path pub = Path.of(key + ".pub");
        if (Files.exists(key) || Files.exists(pub)) throw new ExecutionException(key.getFileName() + " already exists");
        try {
            Files.createDirectories(key.getParent());
        } catch (java.io.IOException e) {
            throw new ExecutionException("Cannot create " + key.getParent() + ": " + e.getMessage(), e);
        }
        GeneralCommandLine cmd = new GeneralCommandLine(keygen(project), "-q", "-t", "ed25519",
                "-C", comment, "-f", key.toString(), "-N", passphrase);
        ProcessOutput out = run(cmd, KEYGEN_TIMEOUT_MS);
        if (out == null || out.isTimeout() || out.getExitCode() != 0 || !Files.exists(key) || !Files.exists(pub)) {
            String why = out == null ? "ssh-keygen could not be started" : out.isTimeout() ? "ssh-keygen timed out" : (out.getStderr() + out.getStdout()).strip();
            throw new ExecutionException(why.isEmpty() ? "ssh-keygen failed" : why);
        }
    }

    /** Whether a private key needs a passphrase: ssh-keygen -y cannot read it with an empty one. */
    static boolean isEncrypted(Path key, @Nullable Project project) {
        if (!Files.isRegularFile(key)) return false;
        ProcessOutput out = run(new GeneralCommandLine(keygen(project), "-y", "-P", "", "-f", key.toString()), 10_000);
        return out != null && out.getExitCode() != 0 && (out.getStderr() + out.getStdout()).toLowerCase().contains("passphrase");
    }

    /**
     * {@code ssh -T user@alias} without prompts. An alias already saved in the config is tested through
     * the file; an unsaved row is tested with its own options and no config file, so the result matches
     * what will be saved.
     */
    static ConnectionResult testConnection(SshAlias row, boolean saved, @Nullable Project project) {
        List<String> args = new ArrayList<>(sshCommand(project));
        args.addAll(List.of("-T", "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=accept-new", "-o", "ConnectTimeout=10"));
        if (SshPaths.isOverridden()) args.addAll(List.of("-o", "UserKnownHostsFile=" + SshPaths.sshDir().resolve("known_hosts")));
        Path key = row.identityFile.isBlank() ? null : SshPaths.resolve(row.identityFile, SshPaths.home());
        if (saved) {
            args.addAll(List.of("-F", SshPaths.configFile().toString()));
        } else {
            args.addAll(List.of("-F", "none", "-o", "HostName=" + (row.hostName.isBlank() ? row.alias : row.hostName)));
            if (key != null) args.addAll(List.of("-o", "IdentitiesOnly=" + (row.identitiesOnly ? "yes" : "no"), "-i", key.toString()));
        }
        args.add((row.user.isBlank() ? "git" : row.user) + "@" + row.alias);
        ProcessOutput out = run(new GeneralCommandLine(args), TEST_TIMEOUT_MS);
        if (out == null) return new ConnectionResult(ConnectionResult.Kind.FAILED, "ssh could not be started: " + args.get(0));
        String output = out.getStderr() + "\n" + out.getStdout();
        boolean encrypted = output.toLowerCase().contains("permission denied") && key != null && isEncrypted(key, project);
        return ConnectionResult.classify(out.getExitCode(), output, out.isTimeout(), encrypted);
    }

    private static @Nullable ProcessOutput run(GeneralCommandLine cmd, int timeoutMs) {
        cmd.withCharset(StandardCharsets.UTF_8).withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE);
        try {
            CapturingProcessHandler handler = new CapturingProcessHandler(cmd);
            handler.getProcessInput().close();
            return handler.runProcess(timeoutMs, true);
        } catch (ExecutionException | java.io.IOException e) {
            return null;
        }
    }
}
