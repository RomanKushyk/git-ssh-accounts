<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# Git SSH Accounts Changelog

## [Unreleased]

## [0.1.0] - 2026-12-15

### Added

- **Settings | Tools | Git SSH Accounts** lists the `Host` aliases in `~/.ssh/config` and adds,
  edits and removes them. Comments, order, spacing and line endings of the rest of the file are kept
  exactly as they were, and the previous file is saved as `config.bak`.
- A new alias can generate its own ed25519 key; **Copy public key** puts the `.pub` text on the
  clipboard for GitHub, GitLab or Bitbucket, and **Test connection** runs `ssh -T` with the ssh Git uses.
- Removing an alias can also delete its key pair, but never a key another alias still uses.
- **Get from VCS | SSH Accounts** clones through an alias: paste `git@github.com:acme/api.git`, pick
  `github-work`, and the URL becomes `git@github-work:acme/api.git`.
- **Git | Switch SSH Account…** points an existing repository's `origin` at another alias, and a
  project whose `origin` uses `github.com` directly offers to switch once.
- Renaming an alias offers to update `origin` in open projects that use the old name.

[Unreleased]: https://github.com/RomanKushyk/git-ssh-accounts/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/RomanKushyk/git-ssh-accounts/commits/v0.1.0
