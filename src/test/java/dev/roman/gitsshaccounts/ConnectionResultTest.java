package dev.roman.gitsshaccounts;

import org.junit.jupiter.api.Test;

import static dev.roman.gitsshaccounts.ConnectionResult.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class ConnectionResultTest {
    static ConnectionResult.Kind kind(int exit, String out) {
        return ConnectionResult.classify(exit, out, false, false).kind();
    }

    @Test
    void hostSuccessMessagesWinOverExitCode() {
        String gh = "Warning: Permanently added 'github.com' (ED25519) to the list of known hosts.\n"
                + "Hi octocat! You've successfully authenticated, but GitHub does not provide shell access.\n";
        ConnectionResult r = ConnectionResult.classify(1, gh, false, false);
        assertEquals(SUCCESS, r.kind());
        assertTrue(r.message().startsWith("Hi octocat!"));
        assertEquals(SUCCESS, kind(0, "Welcome to GitLab, @octocat!"));
        assertEquals(SUCCESS, kind(0, "authenticated via ssh key.\n\nYou can use git to connect to Bitbucket. Shell access is disabled.\n"));
    }

    @Test
    void failures() {
        assertEquals(DENIED, kind(255, "git@github.com: Permission denied (publickey).\n"));
        assertEquals(NEEDS_PASSPHRASE, ConnectionResult.classify(255, "git@github.com: Permission denied (publickey).", false, true).kind());
        assertEquals(UNREACHABLE, kind(255, "ssh: Could not resolve hostname githb.com: Name or service not known"));
        assertEquals(UNREACHABLE, kind(255, "ssh: connect to host github.com port 22: Connection timed out"));
        assertEquals(HOST_KEY, kind(255, "Host key verification failed."));
        assertEquals(TIMEOUT, ConnectionResult.classify(-1, "", true, false).kind());
        ConnectionResult other = ConnectionResult.classify(255, "", false, false);
        assertEquals(FAILED, other.kind());
        assertEquals("ssh exited with code 255", other.message());
    }
}
