# Git SSH Accounts

A JetBrains IDE plugin for people with more than one Git account on one machine, such as a personal
and a work GitHub account. It manages the `Host` aliases in `~/.ssh/config` from the IDE and makes
clones and remotes go through the right alias, so each account uses its own key.

## Why

SSH picks a key per host, not per repository. With two GitHub accounts, `git@github.com:acme/api.git`
authenticates with whichever key ssh tries first, and the usual fix is a `Host` alias per account:

```
# Work account
Host github-work
  HostName github.com
  User git
  IdentityFile ~/.ssh/id_ed25519_work
  IdentitiesOnly yes
```

and cloning `git@github-work:acme/api.git` instead. This plugin keeps those aliases and the URLs that use
them in one place.

## Aliases

**Settings | Tools | Git SSH Accounts** lists every `Host` block with one concrete name.

![Settings | Tools | Git SSH Accounts listing the aliases github-personal and github-work (both github.com) and bitbucket-work (bitbucket.org), each with its user, key file under ~/.ssh and comment, after Copy Public Key confirmed it copied id_ed25519_work.pub](docs/images/settings.png)

- **Add** an alias. It can also generate an ed25519 key in `~/.ssh` (optional passphrase), and it
  writes `IdentitiesOnly yes` by default so ssh doesn't try your other accounts' keys first.
- **Edit** or **Remove** an alias. Removing one can also delete its key pair, but only when no other
  `Host` block, global `IdentityFile` or `Include`d file uses that key.
- **Copy Public Key** puts the `.pub` text on the clipboard for the Git host's SSH keys page.
- **Test Connection** runs `ssh -T` with the ssh Git uses, without prompts. It reports success,
  a refused key, a key that needs its passphrase loaded into ssh-agent, a host-key mismatch, or
  an unreachable server.
- **Renaming** an alias offers to update `origin` in open projects that still use the old name.

Only the lines you change are written. Comments (in any language), order, indentation, `=`
separators, quotes, line endings and a BOM stay as they were. `Host *`, `Match` blocks and
`Include` are shown as "left as they are" and never edited, and new aliases go before a trailing
`Host *` because ssh takes the first value it finds. Each save keeps the previous file as
`config.bak` and refuses to overwrite changes made outside the settings in the meantime. A config
that isn't UTF-8 is shown read-only.

## Cloning and remotes

- **Get from Version Control | SSH Accounts** is Git's own clone form with an **SSH account** picker.
  Paste `git@github.com:acme/api.git` or `https://github.com/acme/api.git`, pick `github-work`, and
  the URL becomes `git@github-work:acme/api.git`.

  ![The Clone Repository dialog's SSH Accounts tab with github-work (Work account (Acme)) picked as the SSH account, which turned the URL into git@github-work:acme/billing-api.git](docs/images/clone.png)

- **Git | Switch SSH Account…** points an existing repository's `origin` at another alias for the
  same server.

  ![The Switch origin of acme-web popup offering github-personal (Personal account) and github-work (Work account (Acme))](docs/images/switch-origin.png)

- When a project opens whose `origin` uses a server directly (for example `github.com`) while aliases
  for that server exist, a notification offers to switch once. Use **Don't show again** to stop it
  for that project.

The stock **Repository URL** tab can't be extended through public API, so the picker lives in its
own tab, like GitHub's and GitLab's.

## Keys and safety

The plugin itself never opens private keys; after a refused test it asks `ssh-keygen -y` whether
the key needs a passphrase. Generated keys are created by `ssh-keygen`, so they get its
owner-only permissions. A passphrase is passed to `ssh-keygen -N` on its command line, where other
local processes could briefly see it; leave it empty and use ssh-agent if that matters. Keys
generated in the settings are deleted again if you close the settings without applying.

ssh and ssh-keygen are found the way Git finds them: `GIT_SSH_COMMAND`, `GIT_SSH`,
`core.sshCommand`, then the OpenSSH bundled with Git for Windows, then `PATH`. A test connection
therefore uses the same ssh and the same agent as a real clone.

## Build

```
./gradlew test buildPlugin verifyPlugin
```

The zip lands in `build/distributions/`. Install it with
**Settings → Plugins → gear → Install Plugin from Disk**, then restart the IDE.

The build downloads WebStorm `platformVersion` from `gradle.properties`, the lowest supported
platform (`sinceBuild` 262), so compiling proves backwards compatibility. To build against an
installed IDE instead, put `platformLocalPath=<IDE install dir>` in `~/.gradle/gradle.properties`.
To verify against an installed IDE instead of downloading the recommended set, put
`verifierLocalPath=<IDE install dir>` there too. CI always checks the recommended set.

To try the plugin without touching your real `~/.ssh`, point it at a scratch directory that holds a
`config` file:

```
./gradlew runIde -PsandboxSshDir=D:/demo/ssh-sandbox
```

This sets the plugin's SSH directory and the sandbox IDE's `GIT_SSH_COMMAND`, so Git's clones and
`known_hosts` use the scratch directory as well.

## Release

CI (`.github/workflows/build.yml`) builds, tests and verifies every push to `main` and every pull
request. `.github/workflows/release.yml` releases when a version bump lands on `main`: a push whose
`version` has no `vX.Y.Z` tag yet is a release.

Add entries under `## [Unreleased]` in `CHANGELOG.md`. To release version `X.Y.Z`:

```
# set version = "X.Y.Z" in build.gradle.kts, then date the changelog section:
./gradlew patchChangelog
git commit -am "chore: release X.Y.Z"
git push origin main   # the push releases it
```

The release job publishes only if `CHANGELOG.md` has notes for that version and the tests and the
Plugin Verifier pass. It tags `vX.Y.Z`, signs the zip, uploads it to JetBrains Marketplace and
creates the GitHub release. It needs the repository secrets `PUBLISH_TOKEN`, `CERTIFICATE_CHAIN`
and `PRIVATE_KEY` (both Base64-encoded), and `PRIVATE_KEY_PASSWORD`; see
[Plugin Signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html).

## License

Copyright 2026 Roman Kushyk. Licensed under the [Apache License 2.0](LICENSE); JetBrains is not a
party to this license.

Not affiliated with GitHub, GitLab or Atlassian. Git is a trademark of Software Freedom Conservancy.

## Maintenance

`untilBuild` is open-ended. The clone tab uses only public API: the `VcsCloneDialogExtension` extension
point, and Git's own clone form via `GitCheckoutProvider.buildVcsCloneComponent`. The URL picker
learns about URL edits through the form's state listener. If a future Git plugin stops reporting
edits there, the picker no longer updates when the URL changes, but cloning still works.

## Verify

Open **Settings | Tools | Git SSH Accounts**: your aliases are listed, and **Test Connection** on one
of them answers with the Git host's greeting, for example `Hi <user>! You've successfully authenticated`.
