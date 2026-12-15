package dev.roman.gitsshaccounts;

import com.intellij.icons.AllIcons;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageDialogBuilder;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.TableView;
import com.intellij.util.ui.ColumnInfo;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.ListTableModel;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Settings | Tools | Git SSH Accounts: the Host aliases of ~/.ssh/config. */
public final class SshAccountsConfigurable implements Configurable {
    private ListTableModel<SshAlias> model;
    private TableView<SshAlias> table;
    private JBLabel others;
    private JBLabel status;
    private SshConfigStore.Snapshot snapshot;
    /** Keys generated since the last apply; deleted if the settings close without saving them. */
    private final Set<Path> generatedKeys = new LinkedHashSet<>();
    /** Keys whose deletion was confirmed while removing a row; deleted after a successful apply. */
    private final Set<Path> keysToDelete = new LinkedHashSet<>();

    @Override
    public String getDisplayName() {
        return "Git SSH Accounts";
    }

    @Override
    public JComponent createComponent() {
        model = new ListTableModel<>(
                column("Alias", a -> a.alias),
                column("Host name", a -> a.hostName),
                column("User", a -> a.user),
                column("Key", a -> a.identityFile),
                column("Comment", a -> a.comment.replace("\n", " / ")));
        table = new TableView<>(model);
        table.getEmptyText().setText("No Host aliases");
        new DoubleClickListener() {
            @Override
            protected boolean onDoubleClick(@NotNull MouseEvent e) {
                if (!editable() || table.getSelectedObject() == null) return false;
                edit();
                return true;
            }
        }.installOn(table);
        JComponent tablePanel = ToolbarDecorator.createDecorator(table)
                .setAddAction(b -> add())
                .setEditAction(b -> edit())
                .setRemoveAction(b -> remove())
                .setAddActionUpdater(e -> editable())
                .setEditActionUpdater(e -> editable())
                .setRemoveActionUpdater(e -> editable())
                .disableUpDownActions()
                .addExtraAction(rowAction("Copy Public Key", AllIcons.Actions.Copy, this::copyPublicKey))
                .addExtraAction(rowAction("Test Connection", AllIcons.Actions.Execute, this::testConnection))
                .createPanel();

        // Short explicit lines: one long label line widens the page past the Settings dialog.
        JBLabel hint = small("<html>Each row is a <code>Host</code> block in the SSH config.<br>"
                + "Clone with <code>git@github-work:acme/api.git</code> to use that row's key.<br>"
                + "The rest of the file stays as it is; the previous version is saved as config.bak.</html>");
        others = small("");
        status = new JBLabel("");
        ActionLink open = new ActionLink("Open " + SshPaths.configFile(), e -> {
            Path path = SshPaths.configFile();
            if (Files.exists(path)) RevealFileAction.openFile(path);
        });
        return FormBuilder.createFormBuilder()
                .addComponent(hint)
                .addComponentFillVertically(tablePanel, 0)
                .addComponent(status)
                .addComponent(others)
                .addComponent(open)
                .getPanel();
    }

    private static JBLabel small(String text) {
        JBLabel label = new JBLabel(text);
        label.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        label.setFontColor(UIUtil.FontColor.BRIGHTER);
        return label;
    }

    private boolean editable() {
        return snapshot != null && snapshot.config() != null;
    }

    // ---- rows ------------------------------------------------------------------------------------

    private List<SshAlias> rowsExcept(@Nullable SshAlias row) {
        List<SshAlias> out = new ArrayList<>(model.getItems());
        out.remove(row);
        return out;
    }

    private void add() {
        AliasDialog dialog = new AliasDialog(table, new SshAlias(), rowsExcept(null));
        if (!dialog.showAndGet()) return;
        if (dialog.generatedKey() != null) generatedKeys.add(dialog.generatedKey());
        model.addRow(dialog.result());
        select(model.getRowCount() - 1);
    }

    private void edit() {
        SshAlias row = table.getSelectedObject();
        if (row == null) return;
        AliasDialog dialog = new AliasDialog(table, row, rowsExcept(row));
        if (!dialog.showAndGet()) return;
        if (dialog.generatedKey() != null) generatedKeys.add(dialog.generatedKey());
        int index = model.indexOf(row);
        model.removeRow(index);
        model.insertRow(index, dialog.result());
        select(index);
    }

    private void remove() {
        SshAlias row = table.getSelectedObject();
        if (row == null) return;
        String offer = null;
        Path key = row.identityFile.isBlank() ? null : SshPaths.resolve(row.identityFile, SshPaths.home());
        if (key != null && Files.isRegularFile(key)
                && !SshPaths.keyUsedElsewhere(row.identityFile, rowsExcept(row), snapshot.config(), SshPaths.sshDir(), SshPaths.home())) {
            offer = row.identityFile;
        }
        RemoveAliasDialog dialog = new RemoveAliasDialog(table, row, offer);
        if (!dialog.showAndGet()) return;
        if (key != null) {
            if (dialog.deleteKey()) keysToDelete.add(key);
            else generatedKeys.remove(key); // the user chose to keep a key generated in this session
        }
        int index = model.indexOf(row);
        model.removeRow(index);
        if (model.getRowCount() > 0) select(Math.min(index, model.getRowCount() - 1));
    }

    private void select(int index) {
        table.getSelectionModel().setSelectionInterval(index, index);
    }

    private DumbAwareAction rowAction(String text, javax.swing.Icon icon, java.util.function.Consumer<SshAlias> run) {
        return new DumbAwareAction(text, null, icon) {
            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                SshAlias row = table.getSelectedObject();
                if (row != null) run.accept(row);
            }

            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(table != null && table.getSelectedObject() != null);
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };
    }

    private void copyPublicKey(SshAlias row) {
        if (row.identityFile.isBlank()) {
            showStatus(row.alias + " has no IdentityFile.", false);
            return;
        }
        Path pub = Path.of(SshPaths.resolve(row.identityFile, SshPaths.home()) + ".pub");
        try {
            String text = Files.readString(pub, StandardCharsets.UTF_8).strip();
            CopyPasteManager.getInstance().setContents(new StringSelection(text));
            showStatus("Copied " + pub.getFileName() + ". Paste it into your Git host's SSH keys page.", true);
        } catch (IOException e) {
            showStatus("Cannot read " + pub + ".", false);
        }
    }

    private void testConnection(SshAlias row) {
        boolean saved = snapshot.aliases().contains(row);
        ConnectionResult r = ProgressManager.getInstance().runProcessWithProgressSynchronously(
                (ThrowableComputable<ConnectionResult, RuntimeException>) () -> SshTools.testConnection(row, saved, null),
                "Testing " + row.alias, false, null);
        String text = switch (r.kind()) {
            case SUCCESS -> row.alias + ": " + r.message();
            case NEEDS_PASSPHRASE -> row.alias + ": " + r.message() + " Run ssh-add for the key and test again.";
            case DENIED -> row.alias + ": the server refused the key. Is the public key added to this account? (" + r.message() + ")";
            case HOST_KEY -> row.alias + ": the server's host key doesn't match known_hosts. (" + r.message() + ")";
            case UNREACHABLE -> row.alias + ": cannot reach the server. (" + r.message() + ")";
            case TIMEOUT -> row.alias + ": " + r.message();
            case FAILED -> row.alias + ": " + r.message();
        };
        showStatus(text, r.kind() == ConnectionResult.Kind.SUCCESS);
    }

    private void showStatus(String text, boolean ok) {
        status.setIcon(ok ? AllIcons.General.InspectionsOK : AllIcons.General.Warning);
        // Fixed width so a long ssh message wraps instead of widening the page.
        status.setText("<html><div style='width:" + JBUIScale.scale(340) + "px'>" + StringUtil.escapeXmlEntities(text) + "</div></html>");
    }

    // ---- Configurable ----------------------------------------------------------------------------

    @Override
    public boolean isModified() {
        return editable() && (!model.getItems().equals(snapshot.aliases()) || !keysToDelete.isEmpty());
    }

    @Override
    public void reset() {
        deleteUnusedGeneratedKeys(List.of());
        keysToDelete.clear();
        snapshot = SshConfigStore.read();
        List<SshAlias> rows = new ArrayList<>();
        for (SshAlias a : snapshot.aliases()) rows.add(a.copy());
        model.setItems(rows);
        status.setIcon(null);
        status.setText("");
        if (snapshot.error() != null) {
            status.setIcon(AllIcons.General.Error);
            status.setText(snapshot.error());
        }
        List<String> other = new ArrayList<>();
        if (snapshot.config() != null) {
            other.addAll(snapshot.config().otherBlocks());
            for (String inc : snapshot.config().includes()) other.add("Include " + inc);
        }
        others.setText(other.isEmpty() ? "" : "Not shown, left as they are: " + String.join(", ", other));
    }

    @Override
    public void apply() throws ConfigurationException {
        if (!editable()) return;
        List<SshAlias> rows = model.getItems();
        for (SshAlias row : rows) {
            String problem = row.problem(rowsExcept(row));
            if (problem != null) throw new ConfigurationException(problem);
        }
        Path path = snapshot.path();
        SshConfigStore.saveOpenDocument(path);
        SshConfigFile config;
        try {
            config = SshConfigFile.parse(snapshot.bytes());
        } catch (IOException e) {
            throw new ConfigurationException(e.getMessage());
        }
        Map<String, SshAlias> saved = new HashMap<>();
        for (SshAlias a : config.aliases()) saved.put(a.alias, a);
        Set<String> kept = new LinkedHashSet<>();
        for (SshAlias row : rows) if (row.originalAlias != null) kept.add(row.originalAlias);
        for (String alias : saved.keySet()) if (!kept.contains(alias)) config.remove(alias);
        List<SshAlias> renamed = new ArrayList<>();
        for (SshAlias row : rows) {
            if (row.originalAlias == null) {
                config.add(row);
            } else {
                config.update(saved.get(row.originalAlias), row);
                if (!row.alias.equals(row.originalAlias)) renamed.add(row);
            }
        }
        try {
            SshConfigStore.write(path, snapshot.bytes(), config.toBytes());
        } catch (IOException e) {
            throw new ConfigurationException(e.getMessage(), "Cannot Save SSH Config");
        }
        for (Path key : keysToDelete) {
            if (rows.stream().noneMatch(r -> SshPaths.sameFile(r.identityFile, key.toString(), SshPaths.home()))) deleteKeyPair(key);
        }
        keysToDelete.clear();
        deleteUnusedGeneratedKeys(rows);
        reset();
        for (SshAlias row : renamed) offerOriginUpdate(row.originalAlias, row);
    }

    /** Remotes still pointing at a renamed alias stop resolving; fix the ones in open projects. */
    private void offerOriginUpdate(String oldAlias, SshAlias renamed) {
        List<Origins.RepoOrigin> affected = Origins.usingAlias(oldAlias);
        if (affected.isEmpty()) {
            Messages.showInfoMessage(table, "Repositories whose origin still uses " + oldAlias + " will fail to connect.\n"
                    + "Use Git | Switch SSH Account in those projects.", "Alias Renamed");
            return;
        }
        List<String> names = affected.stream().map(o -> o.project().getName() + " / " + o.repository().getRoot().getName()).toList();
        boolean update = MessageDialogBuilder.yesNo("Alias Renamed", "These open repositories use " + oldAlias + " in origin:\n  "
                        + String.join("\n  ", names) + "\n\nSwitch them to " + renamed.alias + "? Repositories elsewhere "
                        + "need Git | Switch SSH Account.")
                .yesText("Update Origin").noText("Leave")
                .ask(table);
        if (!update) return;
        Map<Project, List<Origins.RepoOrigin>> byProject = new HashMap<>();
        for (Origins.RepoOrigin o : affected) byProject.computeIfAbsent(o.project(), p -> new ArrayList<>()).add(o);
        byProject.forEach((project, list) ->
                Origins.setUrls(project, list, list.stream().map(o -> o.parsed().through(renamed)).toList()));
    }

    private void deleteUnusedGeneratedKeys(List<SshAlias> rows) {
        for (Path key : generatedKeys) {
            if (rows.stream().noneMatch(r -> SshPaths.sameFile(r.identityFile, key.toString(), SshPaths.home()))) deleteKeyPair(key);
        }
        generatedKeys.clear();
    }

    private static void deleteKeyPair(Path key) {
        try {
            Files.deleteIfExists(key);
            Files.deleteIfExists(Path.of(key + ".pub"));
        } catch (IOException ignored) {
            // Leaving a key file behind is harmless; the config no longer refers to it.
        }
    }

    @Override
    public void disposeUIResources() {
        deleteUnusedGeneratedKeys(List.of());
        keysToDelete.clear();
        model = null;
        table = null;
        others = null;
        status = null;
        snapshot = null;
    }

    private static ColumnInfo<SshAlias, String> column(String name, Function<SshAlias, String> getter) {
        return new ColumnInfo<>(name) {
            @Override
            public String valueOf(SshAlias alias) {
                return getter.apply(alias);
            }
        };
    }
}
