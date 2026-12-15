package dev.roman.gitsshaccounts;

import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import git4idea.commands.Git;
import git4idea.commands.GitCommandResult;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Reads and changes repositories' {@code origin} through Git4Idea. */
final class Origins {
    static final String NOTIFICATION_GROUP = "Git SSH Accounts";

    /** A repository and its parsed origin URL. */
    record RepoOrigin(Project project, GitRepository repository, String url, GitUrl parsed) {}

    private Origins() {}

    static @Nullable RepoOrigin origin(Project project, GitRepository repo) {
        for (GitRemote remote : repo.getRemotes()) {
            if (!GitRemote.ORIGIN.equals(remote.getName())) continue;
            String url = remote.getFirstUrl();
            GitUrl parsed = GitUrl.parse(url);
            return parsed == null ? null : new RepoOrigin(project, repo, url, parsed);
        }
        return null;
    }

    static List<RepoOrigin> origins(Project project) {
        List<RepoOrigin> out = new ArrayList<>();
        for (GitRepository repo : GitRepositoryManager.getInstance(project).getRepositories()) {
            RepoOrigin o = origin(project, repo);
            if (o != null) out.add(o);
        }
        return out;
    }

    /** Origins in every open project whose host is {@code alias}. */
    static List<RepoOrigin> usingAlias(String alias) {
        List<RepoOrigin> out = new ArrayList<>();
        for (Project p : ProjectManager.getInstance().getOpenProjects()) {
            if (p.isDisposed()) continue;
            for (RepoOrigin o : origins(p)) if (o.parsed().host().equalsIgnoreCase(alias)) out.add(o);
        }
        return out;
    }

    /** Sets each origin URL in the background, like Git | Manage Remotes does, and reports the outcome. */
    static void setUrls(Project project, List<RepoOrigin> origins, List<String> newUrls) {
        new Task.Backgroundable(project, "Updating origin", false) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                List<String> done = new ArrayList<>(), failed = new ArrayList<>();
                for (int i = 0; i < origins.size(); i++) {
                    RepoOrigin o = origins.get(i);
                    GitCommandResult r = Git.getInstance().setRemoteUrl(o.repository(), GitRemote.ORIGIN, newUrls.get(i));
                    String name = o.repository().getRoot().getName();
                    if (r.success()) {
                        o.repository().update();
                        done.add(name + ": " + newUrls.get(i));
                    } else {
                        failed.add(name + ": " + r.getErrorOutputAsJoinedString());
                    }
                }
                if (!done.isEmpty()) notifyUser(project, "Origin updated", String.join("<br>", done), NotificationType.INFORMATION);
                if (!failed.isEmpty()) notifyUser(project, "Could not update origin", String.join("<br>", failed), NotificationType.ERROR);
            }
        }.queue();
    }

    static void notifyUser(@Nullable Project project, String title, String content, NotificationType type) {
        NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
                .createNotification(title, content, type)
                .notify(project);
    }
}
