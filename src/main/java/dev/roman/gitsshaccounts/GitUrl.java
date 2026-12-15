package dev.roman.gitsshaccounts;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A remote URL reduced to the parts an SSH alias replaces: scp-like {@code user@host:path},
 * {@code ssh://[user@]host[:port]/path} and {@code https://host/path}. Local paths are not URLs here.
 */
record GitUrl(boolean sshScheme, String user, String host, String port, String path) {
    private static final Pattern SSH = Pattern.compile("^(?:git\\+)?ssh://(?:([^@/]+)@)?([^/:]+)(?::(\\d+))?/(.*)$");
    private static final Pattern WEB = Pattern.compile("^(?:https?|git)://(?:[^@/]+@)?([^/:]+)(?::\\d+)?/(.*)$");
    private static final Pattern SCP = Pattern.compile("^(?:([^@/:\\s]+)@)?([^@/:\\s]+):(?!//)(.+)$");

    static GitUrl parse(String url) {
        if (url == null) return null;
        String u = url.strip();
        Matcher m = SSH.matcher(u);
        if (m.matches()) return new GitUrl(true, m.group(1), m.group(2), m.group(3), m.group(4));
        m = WEB.matcher(u);
        if (m.matches()) return new GitUrl(false, null, m.group(1), null, m.group(2));
        m = SCP.matcher(u);
        // A one-letter "host" is a Windows drive (C:/repo), not a remote.
        if (m.matches() && m.group(2).length() > 1) return new GitUrl(false, m.group(1), m.group(2), null, m.group(3));
        return null;
    }

    /** The same repository through {@code alias}; ssh:// stays ssh://, anything else becomes scp-like. */
    String through(SshAlias alias) {
        String user = !alias.user.isBlank() ? alias.user : this.user != null ? this.user : "git";
        if (sshScheme) return "ssh://" + user + "@" + alias.alias + (port != null ? ":" + port : "") + "/" + path;
        return user + "@" + alias.alias + ":" + path;
    }

    /** The alias whose name is this URL's host, if any. */
    SshAlias currentAlias(List<SshAlias> aliases) {
        for (SshAlias a : aliases) if (a.alias.equalsIgnoreCase(host)) return a;
        return null;
    }

    /**
     * Aliases that reach the same server as this URL: those whose HostName is the URL's host, or, when
     * the host already is an alias, every alias sharing that alias's HostName.
     */
    List<SshAlias> candidates(List<SshAlias> aliases) {
        SshAlias current = currentAlias(aliases);
        String server = current != null ? effectiveHost(current) : host;
        List<SshAlias> out = new ArrayList<>();
        for (SshAlias a : aliases) if (effectiveHost(a).equalsIgnoreCase(server)) out.add(a);
        return out;
    }

    private static String effectiveHost(SshAlias a) {
        return a.hostName.isBlank() ? a.alias : a.hostName;
    }
}
