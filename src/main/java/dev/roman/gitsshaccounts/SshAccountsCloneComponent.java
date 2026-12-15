package dev.roman.gitsshaccounts;

import com.intellij.dvcs.ui.DvcsCloneDialogComponent;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vcs.CheckoutProvider;
import com.intellij.openapi.vcs.ui.VcsCloneComponent;
import com.intellij.openapi.vcs.ui.cloneDialog.VcsCloneDialogComponentStateListener;
import com.intellij.openapi.vcs.ui.cloneDialog.VcsCloneDialogExtensionComponent;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import git4idea.checkout.GitCheckoutProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Git's own clone form (URL, directory, validation) with an SSH account picker above it. Picking an
 * account rewrites the URL's host to that alias, so the clone uses the alias's key.
 */
final class SshAccountsCloneComponent extends VcsCloneDialogExtensionComponent {
    private static final String KEEP = "Keep the URL as it is";

    private final Project project;
    private final VcsCloneComponent git;
    private final ComboBox<Object> accounts = new ComboBox<>();
    private final JBLabel hint = new JBLabel();
    private final JPanel view = new JPanel(new BorderLayout());
    private List<SshAlias> aliases = List.of();
    private boolean updating;

    SshAccountsCloneComponent(Project project, ModalityState modality) {
        this.project = project;
        GitCheckoutProvider provider = CheckoutProvider.EXTENSION_POINT_NAME.findExtensionOrFail(GitCheckoutProvider.class);
        git = provider.buildVcsCloneComponent(project, modality, new VcsCloneDialogComponentStateListener() {
            @Override
            public void onOkActionNameChanged(@NotNull String name) {
                getDialogStateListener().onOkActionNameChanged(name);
            }

            @Override
            public void onOkActionEnabled(boolean enabled) {
                // Git's form reports every URL edit here.
                getDialogStateListener().onOkActionEnabled(enabled);
                urlChanged();
            }

            @Override
            public void onListItemChanged() {
                getDialogStateListener().onListItemChanged();
            }
        });
        Disposer.register(this, git);

        accounts.setRenderer(new TextRenderer<>(o -> o instanceof SshAlias a
                ? a.alias + (a.comment.isBlank() ? "" : "  (" + a.comment.replace("\n", " / ") + ")") : String.valueOf(o)));
        accounts.addActionListener(e -> accountChosen());
        hint.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        hint.setFontColor(UIUtil.FontColor.BRIGHTER);
        ActionLink settings = new ActionLink("Manage SSH accounts…", e -> {
            ShowSettingsUtil.getInstance().showSettingsDialog(project, SshAccountsConfigurable.class);
            reloadAliases();
        });

        JComponent top = FormBuilder.createFormBuilder()
                .addLabeledComponent("SSH account:", accounts)
                .addComponentToRightColumn(hint)
                .addComponentToRightColumn(settings)
                .getPanel();
        top.setBorder(JBUI.Borders.empty(UIUtil.PANEL_REGULAR_INSETS.top / 2, UIUtil.PANEL_REGULAR_INSETS.left, 0, UIUtil.PANEL_REGULAR_INSETS.right));
        view.add(top, BorderLayout.NORTH);
        view.add(git.getView(), BorderLayout.CENTER);
        reloadAliases();
    }

    private void reloadAliases() {
        aliases = SshConfigStore.aliases();
        urlChanged();
    }

    private @Nullable String url() {
        return git instanceof DvcsCloneDialogComponent d ? d.getUrl() : null;
    }

    /** Lists the accounts that reach the URL's server and selects the one the URL already uses. */
    private void urlChanged() {
        if (updating) return;
        updating = true;
        try {
            GitUrl parsed = GitUrl.parse(url());
            List<SshAlias> candidates = parsed == null ? List.of() : parsed.candidates(aliases);
            List<Object> items = new ArrayList<>();
            items.add(KEEP);
            items.addAll(candidates);
            accounts.removeAllItems();
            for (Object item : items) accounts.addItem(item);
            SshAlias current = parsed == null ? null : parsed.currentAlias(aliases);
            accounts.setSelectedItem(current != null ? current : KEEP);
            accounts.setEnabled(candidates.size() > 0);
            if (aliases.isEmpty()) hint.setText("No Host aliases in " + SshPaths.configFile() + " yet.");
            else if (parsed == null) hint.setText("Paste an SSH or HTTPS URL to pick the account to clone with.");
            else if (candidates.isEmpty()) hint.setText("No alias has HostName " + parsed.host() + ".");
            else if (current != null) hint.setText("Cloning as " + current.alias + ".");
            else hint.setText("Pick the account whose key should be used for " + parsed.host() + ".");
        } finally {
            updating = false;
        }
    }

    private void accountChosen() {
        if (updating || !(accounts.getSelectedItem() instanceof SshAlias alias)) return;
        GitUrl parsed = GitUrl.parse(url());
        if (parsed == null || !(git instanceof VcsCloneComponent.WithSettableUrl settable)) return;
        String rewritten = parsed.through(alias);
        if (!rewritten.equals(url())) settable.setUrl(rewritten);
    }

    @Override
    public @NotNull JComponent getView() {
        return view;
    }

    @Override
    public void doClone(@NotNull CheckoutProvider.Listener listener) {
        git.doClone(listener);
    }

    @Override
    public @NotNull List<ValidationInfo> doValidateAll() {
        return git.doValidateAll();
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return git.getPreferredFocusedComponent();
    }

    @Override
    public void onComponentSelected() {
        reloadAliases();
        getDialogStateListener().onOkActionNameChanged(git.getOkButtonText());
        getDialogStateListener().onOkActionEnabled(git instanceof DvcsCloneDialogComponent d && !d.getUrl().isBlank());
        git.onComponentSelected(getDialogStateListener());
    }
}
