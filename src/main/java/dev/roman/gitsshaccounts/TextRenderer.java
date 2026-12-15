package dev.roman.gitsshaccounts;

import com.intellij.ui.SimpleListCellRenderer;
import org.jetbrains.annotations.NotNull;

import javax.swing.JList;
import java.util.function.Function;

/** A list renderer showing one line of text per item. */
final class TextRenderer<T> extends SimpleListCellRenderer<T> {
    private final Function<? super T, String> text;

    TextRenderer(Function<? super T, String> text) {
        this.text = text;
    }

    @Override
    public void customize(@NotNull JList<? extends T> list, T value, int index, boolean selected, boolean hasFocus) {
        setText(value == null ? "" : text.apply(value));
    }
}
