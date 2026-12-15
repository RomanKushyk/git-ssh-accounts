package dev.roman.gitsshaccounts;

import org.junit.jupiter.api.Test;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SshConfigFileTest {
    // Shaped like a real multi-account file: comments above each Host (one in Cyrillic), two aliases
    // sharing a key, a Bitbucket alias, and defaults at the end.
    static final String SAMPLE = String.join("\n",
            "# Особистий акаунт",
            "Host github-home",
            "  HostName github.com",
            "  User git",
            "  IdentityFile ~/.ssh/id_ed25519_home",
            "",
            "# Work account",
            "Host github-work",
            "  HostName github.com",
            "  User git",
            "  IdentityFile ~/.ssh/id_ed25519_work",
            "",
            "Host bitbucket-work",
            "  HostName bitbucket.org",
            "  User git",
            "  IdentityFile ~/.ssh/id_ed25519_work",
            "") ;

    static SshConfigFile parse(String text) {
        try {
            return SshConfigFile.parse(text.getBytes(StandardCharsets.UTF_8));
        } catch (CharacterCodingException e) {
            throw new AssertionError(e);
        }
    }

    static String text(SshConfigFile f) {
        return new String(f.toBytes(), StandardCharsets.UTF_8);
    }

    static SshAlias alias(String name, String host, String key) {
        SshAlias a = new SshAlias();
        a.alias = name;
        a.hostName = host;
        a.user = "git";
        a.identityFile = key;
        return a;
    }

    @Test
    void unchangedFileRoundTripsByteForByte() throws Exception {
        String[] samples = {
                SAMPLE,
                SAMPLE.replace("\n", "\r\n"),
                "\uFEFF" + SAMPLE,
                "Host a\n  HostName x", // no final newline
                "host=a\n\thostname = x # trailing comment\n  IdentityFile \"C:/My Keys/id\"\n",
                "Include config.d/*\n\nHost *\n  AddKeysToAgent yes\n\nMatch all\n  ServerAliveInterval 60\n",
                "Host a\r\n  HostName x\n", // mixed endings
                "",
        };
        for (String s : samples) {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(bytes, SshConfigFile.parse(bytes).toBytes(), s);
        }
    }

    @Test
    void refusesInvalidUtf8() {
        byte[] cp1251 = {(byte) 0x23, (byte) 0x20, (byte) 0xCF, (byte) 0xF0, (byte) 0x0A};
        assertThrows(CharacterCodingException.class, () -> SshConfigFile.parse(cp1251));
    }

    @Test
    void readsAliasesWithComments() {
        List<SshAlias> aliases = parse(SAMPLE).aliases();
        assertEquals(3, aliases.size());
        SshAlias home = aliases.get(0);
        assertEquals("github-home", home.alias);
        assertEquals("github-home", home.originalAlias);
        assertEquals("github.com", home.hostName);
        assertEquals("git", home.user);
        assertEquals("~/.ssh/id_ed25519_home", home.identityFile);
        assertEquals("Особистий акаунт", home.comment);
        assertEquals("", aliases.get(2).comment);
    }

    @Test
    void parsesEqualsSeparatorsQuotesAndTrailingComments() {
        SshConfigFile f = parse("host=a\n\thostname = x # main\n  IdentityFile \"C:/My Keys/id\"\n  identitiesonly YES\n");
        SshAlias a = f.aliases().get(0);
        assertEquals("a", a.alias);
        assertEquals("x", a.hostName);
        assertEquals("C:/My Keys/id", a.identityFile);
        assertTrue(a.identitiesOnly);
    }

    @Test
    void wildcardMultiPatternAndMatchBlocksAreNotAliases() {
        SshConfigFile f = parse("Host *\n  User x\nHost a b\n  HostName y\nHost git-*\nMatch host z\nHost !c\nHost real\n");
        assertEquals(List.of("real"), f.aliases().stream().map(a -> a.alias).toList());
        assertEquals(List.of("Host *", "Host a b", "Host git-*", "Match host z", "Host !c"), f.otherBlocks());
    }

    @Test
    void editChangesOnlyTheEditedLine() {
        SshConfigFile f = parse(SAMPLE);
        SshAlias before = f.aliases().get(1);
        SshAlias after = before.copy();
        after.identityFile = "~/.ssh/id_new";
        f.update(before, after);
        assertEquals(SAMPLE.replace("  IdentityFile ~/.ssh/id_ed25519_work\n\nHost bitbucket",
                "  IdentityFile ~/.ssh/id_new\n\nHost bitbucket"), text(f));
    }

    @Test
    void editKeepsSeparatorAndTrailingCommentAndCrlf() {
        String src = "Host a\r\n\thostname = x # main\r\n";
        SshConfigFile f = parse(src);
        SshAlias before = f.aliases().get(0);
        SshAlias after = before.copy();
        after.hostName = "y";
        f.update(before, after);
        assertEquals("Host a\r\n\thostname = y # main\r\n", text(f));
    }

    @Test
    void renameRewritesHeaderOnly() {
        SshConfigFile f = parse(SAMPLE);
        SshAlias before = f.aliases().get(0);
        SshAlias after = before.copy();
        after.alias = "github-personal";
        f.update(before, after);
        assertEquals(SAMPLE.replace("Host github-home", "Host github-personal"), text(f));
    }

    @Test
    void addingAndRemovingFieldsUsesBlockIndent() {
        SshConfigFile f = parse("Host a\n\tHostName x\n\nHost b\n  HostName y\n");
        SshAlias before = f.aliases().get(0);
        SshAlias after = before.copy();
        after.identitiesOnly = true;
        after.user = "git";
        f.update(before, after);
        assertEquals("Host a\n\tHostName x\n\tUser git\n\tIdentitiesOnly yes\n\nHost b\n  HostName y\n", text(f));

        SshAlias again = f.aliases().get(0);
        SshAlias cleared = again.copy();
        cleared.user = "";
        cleared.identitiesOnly = false;
        f.update(again, cleared);
        assertEquals("Host a\n\tHostName x\n\nHost b\n  HostName y\n", text(f));
    }

    @Test
    void commentChangeReplacesOnlyTheComment() {
        SshConfigFile f = parse(SAMPLE);
        SshAlias before = f.aliases().get(2);
        SshAlias after = before.copy();
        after.comment = "Bitbucket робочий";
        f.update(before, after);
        assertEquals(SAMPLE.replace("\nHost bitbucket-work", "\n# Bitbucket робочий\nHost bitbucket-work"), text(f));
    }

    @Test
    void addAppendsBlockSeparatedByBlankLine() {
        SshConfigFile f = parse(SAMPLE);
        SshAlias a = alias("gitlab-oss", "gitlab.com", "~/.ssh/id_ed25519_oss");
        a.identitiesOnly = true;
        a.comment = "OSS";
        f.add(a);
        assertEquals(SAMPLE + "\n# OSS\nHost gitlab-oss\n  HostName gitlab.com\n  User git\n"
                + "  IdentityFile ~/.ssh/id_ed25519_oss\n  IdentitiesOnly yes\n", text(f));
    }

    @Test
    void addGoesBeforeTrailingDefaults() {
        String src = "Host a\n  HostName x\n\n# defaults\nHost *\n  AddKeysToAgent yes\n";
        SshConfigFile f = parse(src);
        f.add(alias("b", "y", ""));
        assertEquals("Host a\n  HostName x\n\nHost b\n  HostName y\n  User git\n\n# defaults\nHost *\n  AddKeysToAgent yes\n", text(f));
    }

    @Test
    void addToFileWithoutFinalNewlineOrEmptyFile() {
        SshConfigFile f = parse("Host a\n  HostName x");
        f.add(alias("b", "y", ""));
        assertEquals("Host a\n  HostName x\n\nHost b\n  HostName y\n  User git", text(f));

        SshConfigFile empty = SshConfigFile.empty();
        empty.add(alias("b", "y", "C:/My Keys/id"));
        String nl = System.lineSeparator();
        assertEquals("Host b" + nl + "  HostName y" + nl + "  User git" + nl + "  IdentityFile \"C:/My Keys/id\"" + nl, text(empty));
    }

    @Test
    void removeDropsBlockWithItsComments() {
        SshConfigFile f = parse(SAMPLE);
        f.remove("github-work");
        assertEquals(SAMPLE.replace("# Work account\nHost github-work\n  HostName github.com\n  User git\n"
                + "  IdentityFile ~/.ssh/id_ed25519_work\n\n", ""), text(f));
    }

    @Test
    void removeLastBlockLeavesNoTrailingBlankLines() {
        SshConfigFile f = parse(SAMPLE);
        f.remove("bitbucket-work");
        assertEquals(SAMPLE.substring(0, SAMPLE.indexOf("\nHost bitbucket-work")), text(f));
    }

    @Test
    void removeFirstBlockOfCrlfFile() {
        String crlf = SAMPLE.replace("\n", "\r\n");
        SshConfigFile f = parse(crlf);
        f.remove("github-home");
        assertEquals(crlf.substring(crlf.indexOf("# Work account")), text(f));
    }

    @Test
    void reportsIncludesAndIdentityFilesOutsideAliases() {
        SshConfigFile f = parse("Include config.d/* other\nIdentityFile ~/.ssh/global\nHost a\n  IdentityFile ~/.ssh/a\nHost *\n  IdentityFile ~/.ssh/star\n");
        assertEquals(List.of("config.d/*", "other"), f.includes());
        assertEquals(List.of("~/.ssh/global", "~/.ssh/star"), f.identityFilesOutsideAliases());
    }
}
