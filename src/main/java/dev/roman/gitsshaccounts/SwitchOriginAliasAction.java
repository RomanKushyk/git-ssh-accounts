package dev.roman.gitsshaccounts;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Git | Switch SSH Account…: points a repository's origin at another Host alias. */
public final class SwitchOriginAliasAction extends DumbAwareAction {
    @Override
    public void update(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        e.getPresentation().setEnabledAndVisible(project != null
                && !GitRepositoryManager.getInstance(project).getRepositories().isEmpty());
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) return;
        List<Origins.RepoOrigin> origins = Origins.origins(project);
        if (origins.isEmpty()) {
            Messages.showInfoMessage(project, "No repository in this project has an SSH or HTTPS origin.", "Switch SSH Account");
            return;
        }
        if (origins.size() == 1) {
            chooseAccount(project, origins.get(0));
            return;
        }
        JBPopupFactory.getInstance().createPopupChooserBuilder(origins)
                .setTitle("Repository")
                .setRenderer(new TextRenderer<Origins.RepoOrigin>(o -> o.repository().getRoot().getName() + "  " + o.url()))
                .setItemChosenCallback(o -> chooseAccount(project, o))
                .createPopup()
                .showCenteredInCurrentWindow(project);
    }

    /** Shows the accounts that reach the origin's server; the chosen one becomes origin's host. */
    static void chooseAccount(Project project, Origins.RepoOrigin origin) {
        List<SshAlias> aliases = SshConfigStore.aliases();
        List<SshAlias> candidates = origin.parsed().candidates(aliases);
        if (candidates.isEmpty()) {
            int answer = Messages.showOkCancelDialog(project, "No Host alias in " + SshPaths.configFile() + " has HostName "
                    + origin.parsed().host() + ".", "Switch SSH Account", "Add Alias…", Messages.getCancelButton(), null);
            if (answer == Messages.OK) ShowSettingsUtil.getInstance().showSettingsDialog(project, SshAccountsConfigurable.class);
            return;
        }
        SshAlias current = origin.parsed().currentAlias(aliases);
        JBPopupFactory.getInstance().createPopupChooserBuilder(candidates)
                .setTitle("Switch origin of " + origin.repository().getRoot().getName())
                .setRenderer(new TextRenderer<SshAlias>(a -> a.alias + (a == current ? "  (current)" : "")
                        + (a.comment.isBlank() ? "" : "  " + a.comment.replace("\n", " / "))))
                .setSelectedValue(current, true)
                .setItemChosenCallback(a -> {
                    if (a != current) Origins.setUrls(project, List.of(origin), List.of(origin.parsed().through(a)));
                })
                .createPopup()
                .showCenteredInCurrentWindow(project);
    }
}
