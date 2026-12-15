package dev.roman.gitsshaccounts;

import com.intellij.execution.ExecutionException;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;

import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.event.DocumentEvent;
import java.awt.Component;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Adds or edits one alias; can generate the alias's key pair on OK. */
final class AliasDialog extends DialogWrapper {
    private static final String[] HOSTS = {"github.com", "gitlab.com", "bitbucket.org"};

    private final SshAlias row;
    private final List<SshAlias> others;
    private Path generatedKey;

    private final JBTextField alias = new JBTextField();
    private final ComboBox<String> host = new ComboBox<>(HOSTS);
    private final JBTextField user = new JBTextField();
    private final JBTextField comment = new JBTextField();
    private final JBRadioButton useExisting = new JBRadioButton("Use an existing key");
    private final JBRadioButton generate = new JBRadioButton("Generate a new ed25519 key");
    private final TextFieldWithBrowseButton existingKey = new TextFieldWithBrowseButton();
    private final JBTextField keyFile = new JBTextField();
    private final JBTextField keyComment = new JBTextField();
    private final JBPasswordField passphrase = new JBPasswordField();
    private final JBPasswordField passphraseAgain = new JBPasswordField();
    private final JBCheckBox identitiesOnly = new JBCheckBox("Offer only this key (IdentitiesOnly yes)");
    private boolean keyFileEdited;

    AliasDialog(Component parent, SshAlias row, List<SshAlias> others) {
        super(parent, true);
        this.row = row.copy();
        this.others = others;
        boolean isNew = row.originalAlias == null;
        setTitle(isNew ? "Add SSH Account" : "Edit SSH Account");

        alias.setText(row.alias);
        host.setEditable(true);
        host.setSelectedItem(row.hostName.isBlank() ? HOSTS[0] : row.hostName);
        user.setText(isNew && row.user.isBlank() ? "git" : row.user);
        comment.setText(row.comment.replace("\n", " / "));
        comment.getEmptyText().setText("Shown as # comment above Host, e.g. Work account");
        existingKey.setText(row.identityFile);
        existingKey.addBrowseFolderListener(null, FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
                .withTitle("Private Key")
                .withShowHiddenFiles(true));
        identitiesOnly.setSelected(isNew || row.identitiesOnly);
        identitiesOnly.setToolTipText("Stops ssh from trying your other accounts' keys first.");

        ButtonGroup group = new ButtonGroup();
        group.add(useExisting);
        group.add(generate);
        (isNew ? generate : useExisting).setSelected(true);
        useExisting.addActionListener(e -> updateEnabled());
        generate.addActionListener(e -> updateEnabled());

        keyFile.setText(defaultKeyFile(row.alias));
        keyComment.setText(row.alias);
        keyFile.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(DocumentEvent e) {
                if (keyFile.isFocusOwner()) keyFileEdited = true;
            }
        });
        alias.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(DocumentEvent e) {
                if (!keyFileEdited) keyFile.setText(defaultKeyFile(alias.getText().strip()));
                keyComment.setText(alias.getText().strip());
            }
        });
        init();
        updateEnabled();
    }

    private static String defaultKeyFile(String alias) {
        return alias.isBlank() ? "id_ed25519" : "id_ed25519_" + alias;
    }

    private void updateEnabled() {
        boolean gen = generate.isSelected();
        existingKey.setEnabled(!gen);
        keyFile.setEnabled(gen);
        keyComment.setEnabled(gen);
        passphrase.setEnabled(gen);
        passphraseAgain.setEnabled(gen);
    }

    @Override
    protected JComponent createCenterPanel() {
        JBLabel note = new JBLabel("<html>An empty passphrase keeps the key unencrypted. A passphrase is passed to ssh-keygen<br>"
                + "on its command line, where other local processes could briefly see it.</html>");
        note.setComponentStyle(UIUtil.ComponentStyle.SMALL);
        note.setFontColor(UIUtil.FontColor.BRIGHTER);
        JComponent generatePanel = FormBuilder.createFormBuilder()
                .setFormLeftIndent(JBUI.scale(20))
                .addLabeledComponent("File in " + SshPaths.sshDir() + ":", keyFile)
                .addLabeledComponent("Key comment:", keyComment)
                .addLabeledComponent("Passphrase:", passphrase)
                .addLabeledComponent("Repeat passphrase:", passphraseAgain)
                .addComponent(note)
                .getPanel();
        JComponent existingPanel = FormBuilder.createFormBuilder()
                .setFormLeftIndent(JBUI.scale(20))
                .addComponent(existingKey)
                .getPanel();
        JComponent panel = FormBuilder.createFormBuilder()
                .addLabeledComponent("Alias (Host):", alias)
                .addLabeledComponent("Host name:", host)
                .addLabeledComponent("User:", user)
                .addLabeledComponent("Comment:", comment)
                .addSeparator()
                .addComponent(useExisting)
                .addComponent(existingPanel)
                .addComponent(generate)
                .addComponent(generatePanel)
                .addComponent(identitiesOnly)
                .getPanel();
        panel.setPreferredSize(JBUI.size(560, -1));
        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return alias;
    }

    private SshAlias collect() {
        SshAlias a = row.copy();
        a.alias = alias.getText().strip();
        Object h = host.getEditor().getItem();
        a.hostName = h == null ? "" : h.toString().strip();
        a.user = user.getText().strip();
        String c = comment.getText().strip();
        // An unchanged multi-line comment is kept as it was.
        a.comment = c.equals(row.comment.replace("\n", " / ")) ? row.comment : c;
        a.identitiesOnly = identitiesOnly.isSelected();
        if (useExisting.isSelected()) {
            String k = existingKey.getText().strip();
            a.identityFile = k.isEmpty() || k.startsWith("~") || k.startsWith("%d") || !Path.of(k).isAbsolute()
                    ? k : SshPaths.toConfigValue(Path.of(k), SshPaths.home());
        }
        return a;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        SshAlias a = collect();
        String problem = a.problem(others);
        if (problem != null) return new ValidationInfo(problem, problem.contains("host name") ? host : alias);
        if (useExisting.isSelected()) {
            if (!a.identityFile.isBlank() && !Files.isRegularFile(SshPaths.resolve(a.identityFile, SshPaths.home()))) {
                return new ValidationInfo("No key file at " + a.identityFile, existingKey.getTextField());
            }
        } else {
            String name = keyFile.getText().strip();
            if (name.isEmpty() || !name.matches("[^\\\\/:*?\"<>|\\s]+")) {
                return new ValidationInfo("Enter a file name without spaces or path separators.", keyFile);
            }
            Path key = SshPaths.sshDir().resolve(name);
            if (Files.exists(key) || Files.exists(Path.of(key + ".pub"))) {
                return new ValidationInfo(name + " already exists in " + SshPaths.sshDir() + ".", keyFile);
            }
            if (!Arrays.equals(passphrase.getPassword(), passphraseAgain.getPassword())) {
                return new ValidationInfo("The passphrases don't match.", passphraseAgain);
            }
        }
        return null;
    }

    @Override
    protected void doOKAction() {
        if (generate.isSelected()) {
            Path key = SshPaths.sshDir().resolve(keyFile.getText().strip());
            String keyCommentText = keyComment.getText().strip();
            String pass = new String(passphrase.getPassword());
            try {
                ProgressManager.getInstance().runProcessWithProgressSynchronously(
                        (ThrowableComputable<Void, ExecutionException>) () -> {
                            SshTools.generateKey(key, keyCommentText, pass, null);
                            return null;
                        }, "Generating Key", false, null);
            } catch (ExecutionException e) {
                setErrorText("ssh-keygen failed: " + e.getMessage());
                return;
            }
            generatedKey = key;
            useExisting.setSelected(true);
            existingKey.setText(SshPaths.toConfigValue(key, SshPaths.home()));
            updateEnabled();
        }
        super.doOKAction();
    }

    SshAlias result() {
        return collect();
    }

    /** The private key generated by this dialog, or null. */
    @Nullable Path generatedKey() {
        return generatedKey;
    }
}
