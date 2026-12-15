package dev.roman.gitsshaccounts;

import java.util.Locale;

/** What {@code ssh -T user@alias} said, classified by its output: Git hosts exit 1 even on success. */
record ConnectionResult(Kind kind, String message) {
    enum Kind { SUCCESS, NEEDS_PASSPHRASE, DENIED, HOST_KEY, UNREACHABLE, TIMEOUT, FAILED }

    static ConnectionResult classify(int exitCode, String output, boolean timedOut, boolean keyEncrypted) {
        String text = output == null ? "" : output;
        String lower = text.toLowerCase(Locale.ROOT);
        String first = firstLine(text);
        if (timedOut) return new ConnectionResult(Kind.TIMEOUT, "No answer within the time limit.");
        // GitHub: "...successfully authenticated, but GitHub does not provide shell access."
        // GitLab: "Welcome to GitLab, @user!"  Bitbucket: "authenticated via ssh key" / "Shell access is disabled".
        if (lower.contains("successfully authenticated") || lower.contains("welcome to gitlab")
                || lower.contains("authenticated via ssh key") || lower.contains("logged in as")
                || lower.contains("shell access")) {
            return new ConnectionResult(Kind.SUCCESS, first);
        }
        if (lower.contains("host key verification failed") || lower.contains("remote host identification has changed")) {
            return new ConnectionResult(Kind.HOST_KEY, first);
        }
        if (lower.contains("could not resolve hostname") || lower.contains("connection timed out")
                || lower.contains("connection refused") || lower.contains("network is unreachable")) {
            return new ConnectionResult(Kind.UNREACHABLE, first);
        }
        if (lower.contains("permission denied")) {
            return keyEncrypted
                    ? new ConnectionResult(Kind.NEEDS_PASSPHRASE, "The key has a passphrase and isn't loaded in ssh-agent.")
                    : new ConnectionResult(Kind.DENIED, first);
        }
        if (exitCode == 0) return new ConnectionResult(Kind.SUCCESS, first);
        return new ConnectionResult(Kind.FAILED, first.isEmpty() ? "ssh exited with code " + exitCode : first);
    }

    /** The first meaningful line, skipping ssh's own "Warning: Permanently added ..." notices. */
    private static String firstLine(String text) {
        for (String line : text.split("\\R")) {
            String l = line.strip();
            if (!l.isEmpty() && !l.startsWith("Warning: Permanently added")) return l;
        }
        return "";
    }
}
