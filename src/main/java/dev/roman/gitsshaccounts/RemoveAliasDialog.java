package dev.roman.gitsshaccounts;

import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.awt.Component;
import java.nio.file.Path;

/** Confirms removing an alias; offers to delete its key pair only when nothing else uses the key. */
final class RemoveAliasDialog extends DialogWrapper {
    private final String message;
    private final @Nullable JBCheckBox deleteKey;

    RemoveAliasDialog(Component parent, SshAlias alias, @Nullable String keyToOffer) {
        super(parent, true);
        setTitle("Remove SSH Account");
        setOKButtonText("Remove");
        message = "Remove Host " + alias.alias + " from the SSH config?";
        String name = keyToOffer == null ? null : Path.of(keyToOffer).getFileName().toString();
        deleteKey = name == null ? null : new JBCheckBox("Also delete its key files " + name + " and " + name + ".pub", false);
        if (deleteKey != null) deleteKey.setToolTipText(keyToOffer);
        init();
    }

    @Override
    protected JComponent createCenterPanel() {
        FormBuilder form = FormBuilder.createFormBuilder().addComponent(new JBLabel(message));
        if (deleteKey != null) form.addComponent(deleteKey);
        return form.getPanel();
    }

    boolean deleteKey() {
        return deleteKey != null && deleteKey.isSelected();
    }
}
