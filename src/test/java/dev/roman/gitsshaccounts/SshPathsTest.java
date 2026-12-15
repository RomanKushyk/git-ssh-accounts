package dev.roman.gitsshaccounts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SshPathsTest {
    @TempDir
    Path home;

    @Test
    void resolvesTildeAndPercentD() {
        assertEquals(home.resolve(".ssh/id"), SshPaths.resolve("~/.ssh/id", home));
        assertEquals(home.resolve(".ssh/id"), SshPaths.resolve("%d/.ssh/id", home));
        assertEquals(home.resolve(".ssh/id"), SshPaths.resolve(home.resolve(".ssh/id").toString(), home));
    }

    @Test
    void writesHomeRelativeWithForwardSlashes() {
        assertEquals("~/.ssh/id_ed25519_work", SshPaths.toConfigValue(home.resolve(".ssh").resolve("id_ed25519_work"), home));
    }

    @Test
    void sameFileAcrossSpellings() {
        assertTrue(SshPaths.sameFile("~/.ssh/id", home.resolve(".ssh/id").toString(), home));
        assertFalse(SshPaths.sameFile("~/.ssh/id", "~/.ssh/id2", home));
        assertFalse(SshPaths.sameFile("", "", home));
    }

    @Test
    void keyUsageCoversRowsGlobalBlocksAndIncludes() throws Exception {
        Path ssh = Files.createDirectories(home.resolve(".ssh"));
        SshConfigFile config = SshConfigFileTest.parse(SshConfigFileTest.SAMPLE);
        List<SshAlias> rows = config.aliases();
        SshAlias home1 = rows.get(0), work = rows.get(1), bb = rows.get(2);

        assertFalse(SshPaths.keyUsedElsewhere(home1.identityFile, List.of(work, bb), config, ssh, home));
        assertTrue(SshPaths.keyUsedElsewhere(work.identityFile, List.of(home1, bb), config, ssh, home));

        SshConfigFile withStar = SshConfigFileTest.parse(SshConfigFileTest.SAMPLE + "Host *\n  IdentityFile ~/.ssh/id_ed25519_home\n");
        assertTrue(SshPaths.keyUsedElsewhere(home1.identityFile, List.of(work, bb), withStar, ssh, home));

        Files.createDirectories(ssh.resolve("config.d"));
        Files.writeString(ssh.resolve("config.d/extra"), "Host other\n  IdentityFile ~/.ssh/id_ed25519_home\n");
        SshConfigFile withInclude = SshConfigFileTest.parse("Include config.d/*\n" + SshConfigFileTest.SAMPLE);
        assertTrue(SshPaths.keyUsedElsewhere(home1.identityFile, List.of(work, bb), withInclude, ssh, home));
        SshConfigFile missingInclude = SshConfigFileTest.parse("Include nowhere/*\n" + SshConfigFileTest.SAMPLE);
        assertFalse(SshPaths.keyUsedElsewhere(home1.identityFile, List.of(work, bb), missingInclude, ssh, home));
    }
}
