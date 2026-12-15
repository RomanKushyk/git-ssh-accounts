package dev.roman.gitsshaccounts;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GitUrlTest {
    static final SshAlias HOME = SshConfigFileTest.alias("github-home", "github.com", "");
    static final SshAlias WORK = SshConfigFileTest.alias("github-work", "github.com", "");
    static final SshAlias BB = SshConfigFileTest.alias("bitbucket-work", "bitbucket.org", "");
    static final List<SshAlias> ALL = List.of(HOME, WORK, BB);

    @Test
    void rewritesScpUrl() {
        GitUrl u = GitUrl.parse("git@github.com:acme/api.git");
        assertEquals("github.com", u.host());
        assertEquals("git@github-work:acme/api.git", u.through(WORK));
    }

    @Test
    void rewritesHttpsToScp() {
        assertEquals("git@github-home:acme/api.git", GitUrl.parse("https://github.com/acme/api.git").through(HOME));
        assertEquals("git@bitbucket-work:team/repo.git", GitUrl.parse("https://user@bitbucket.org/team/repo.git").through(BB));
    }

    @Test
    void keepsSshSchemeAndPort() {
        assertEquals("ssh://git@github-work:2222/acme/api.git", GitUrl.parse("ssh://git@github.com:2222/acme/api.git").through(WORK));
        assertEquals("ssh://git@github-work/acme/api.git", GitUrl.parse("ssh://github.com/acme/api.git").through(WORK));
    }

    @Test
    void keepsNestedGroups() {
        SshAlias gl = SshConfigFileTest.alias("gitlab-oss", "gitlab.com", "");
        assertEquals("git@gitlab-oss:group/sub/repo.git", GitUrl.parse("git@gitlab.com:group/sub/repo.git").through(gl));
    }

    @Test
    void userFallsBackToUrlUserThenGit() {
        SshAlias noUser = SshConfigFileTest.alias("h", "example.com", "");
        noUser.user = "";
        assertEquals("deploy@h:repo", GitUrl.parse("deploy@example.com:repo").through(noUser));
        assertEquals("git@h:repo", GitUrl.parse("https://example.com/repo").through(noUser));
    }

    @Test
    void candidatesByHostNameOrCurrentAlias() {
        assertEquals(List.of(HOME, WORK), GitUrl.parse("git@github.com:a/b.git").candidates(ALL));
        assertEquals(List.of(HOME, WORK), GitUrl.parse("git@github-work:a/b.git").candidates(ALL));
        assertEquals(WORK, GitUrl.parse("git@GitHub-Work:a/b.git").currentAlias(ALL));
        assertNull(GitUrl.parse("git@github.com:a/b.git").currentAlias(ALL));
        assertEquals(List.of(), GitUrl.parse("git@gitlab.com:a/b.git").candidates(ALL));
    }

    @Test
    void rejectsLocalPathsAndJunk() {
        assertNull(GitUrl.parse("C:/repos/x"));
        assertNull(GitUrl.parse("C:\\repos\\x"));
        assertNull(GitUrl.parse("/srv/git/x.git"));
        assertNull(GitUrl.parse(""));
        assertNull(GitUrl.parse(null));
    }
}
