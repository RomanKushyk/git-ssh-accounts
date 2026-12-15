package dev.roman.gitsshaccounts;

import java.util.Objects;

/** One editable {@code Host <alias>} block of the SSH config, as shown in one settings row. */
public final class SshAlias {
    public String alias = "";
    public String hostName = "";
    public String user = "";
    /** As written in the config, e.g. {@code ~/.ssh/id_ed25519_work}. */
    public String identityFile = "";
    public boolean identitiesOnly;
    /** The {@code #} lines directly above {@code Host}, without the {@code #}, joined by newlines. */
    public String comment = "";
    /** The alias this row was read as, or null for a row that isn't in the file yet. */
    public String originalAlias;

    /** Why this row can't be saved next to {@code others}, or null when it can. */
    String problem(Iterable<SshAlias> others) {
        if (alias.isBlank()) return "Enter an alias, for example github-work.";
        if (!alias.matches("[^\\s*?!#\"=,]+")) return "The alias \"" + alias + "\" can't contain spaces or * ? ! # \" = ,";
        if (hostName.isBlank()) return "Enter the host name of " + alias + ", for example github.com.";
        if (hostName.chars().anyMatch(Character::isWhitespace)) return "The host name of " + alias + " can't contain spaces.";
        if (user.chars().anyMatch(Character::isWhitespace)) return "The user of " + alias + " can't contain spaces.";
        for (SshAlias o : others) {
            if (o.alias.equalsIgnoreCase(alias)) return "Two rows use the alias " + alias + ".";
            // Edits are applied by saved name; renaming onto another row's saved name would be ambiguous.
            if (o.originalAlias != null && !alias.equals(originalAlias) && o.originalAlias.equalsIgnoreCase(alias)) {
                return alias + " is still the saved name of another row. Rename that row and apply first.";
            }
        }
        return null;
    }

    public SshAlias copy() {
        SshAlias c = new SshAlias();
        c.alias = alias;
        c.hostName = hostName;
        c.user = user;
        c.identityFile = identityFile;
        c.identitiesOnly = identitiesOnly;
        c.comment = comment;
        c.originalAlias = originalAlias;
        return c;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SshAlias a)) return false;
        return identitiesOnly == a.identitiesOnly && alias.equals(a.alias) && hostName.equals(a.hostName)
                && user.equals(a.user) && identityFile.equals(a.identityFile) && comment.equals(a.comment)
                && Objects.equals(originalAlias, a.originalAlias);
    }

    @Override
    public int hashCode() {
        return Objects.hash(alias, hostName, user, identityFile, identitiesOnly, comment, originalAlias);
    }

    @Override
    public String toString() {
        return alias;
    }
}
