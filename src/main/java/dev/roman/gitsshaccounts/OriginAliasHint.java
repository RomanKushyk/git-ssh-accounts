package dev.roman.gitsshaccounts;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryChangeListener;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * When a repository's origin uses a server directly (git@github.com:…) while aliases for that server
 * exist, suggests once per project and session to switch it to one of them.
 */
public final class OriginAliasHint implements GitRepositoryChangeListener {
    private static final Key<Boolean> SHOWN = Key.create("gitSshAccounts.originHintShown");
    private static final String DISMISSED = "gitSshAccounts.originHintDismissed";

    private final Project project;

    public OriginAliasHint(Project project) {
        this.project = project;
    }

    @Override
    public void repositoryChanged(@NotNull GitRepository repository) {
        if (project.isDisposed() || project.getUserData(SHOWN) != null
                || PropertiesComponent.getInstance(project).getBoolean(DISMISSED)) return;
        Origins.RepoOrigin origin = Origins.origin(project, repository);
        if (origin == null) return;
        List<SshAlias> aliases = SshConfigStore.aliases();
        if (origin.parsed().currentAlias(aliases) != null || origin.parsed().candidates(aliases).isEmpty()) return;
        if (project.getUserData(SHOWN) != null) return;
        project.putUserData(SHOWN, true);

        Notification n = NotificationGroupManager.getInstance().getNotificationGroup(Origins.NOTIFICATION_GROUP)
                .createNotification("Clone uses " + origin.parsed().host() + " directly",
                        repository.getRoot().getName() + "'s origin is " + origin.url()
                                + ". Switch it to one of your SSH accounts so the right key is used?",
                        NotificationType.INFORMATION);
        n.addAction(NotificationAction.createSimpleExpiring("Switch SSH account…",
                () -> SwitchOriginAliasAction.chooseAccount(project, origin)));
        n.addAction(NotificationAction.createSimpleExpiring("Don't show again",
                () -> PropertiesComponent.getInstance(project).setValue(DISMISSED, true)));
        n.notify(project);
    }
}
