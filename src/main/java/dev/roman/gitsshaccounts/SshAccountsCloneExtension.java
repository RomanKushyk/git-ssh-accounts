package dev.roman.gitsshaccounts;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.vcs.ui.cloneDialog.VcsCloneDialogExtension;
import com.intellij.openapi.vcs.ui.cloneDialog.VcsCloneDialogExtensionComponent;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/** The "SSH Accounts" entry in Get from Version Control, next to GitHub and GitLab. */
public final class SshAccountsCloneExtension implements VcsCloneDialogExtension {
    static final Icon ICON = IconLoader.getIcon("/icons/sshAccount.svg", SshAccountsCloneExtension.class);

    @Override
    public @NotNull String getName() {
        return "SSH Accounts";
    }

    @Override
    public @NotNull Icon getIcon() {
        return ICON;
    }

    @Override
    public String getTooltip() {
        return "Clone through a Host alias from ~/.ssh/config";
    }

    @Override
    public @NotNull VcsCloneDialogExtensionComponent createMainComponent(@NotNull Project project, @NotNull ModalityState modalityState) {
        return new SshAccountsCloneComponent(project, modalityState);
    }
}
