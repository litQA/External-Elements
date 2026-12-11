package net.litqa.externalelements.ui;

import net.mcreator.ui.init.L10N;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Font;
import java.awt.Window;
import java.util.List;

/**
 * Small window with a progress bar and a log, shown while a longer task runs in the background.
 *
 * <p>The window is model-less, so the caller keeps working: the task reports through {@link #append(String)} and closes
 * the window with {@link #close()} once it is done.
 */
public final class ProgressWindow extends JDialog {

    private final JTextArea logArea = new JTextArea(12, 60);
    private final JProgressBar progressBar = new JProgressBar();

    public ProgressWindow(Component parent, String title) {
        super(windowOf(parent), title, Dialog.ModalityType.MODELESS);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(620, 320);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(content);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder(L10N.t("plugin.external_elements.progress.log")));

        progressBar.setIndeterminate(true);
        content.add(progressBar, BorderLayout.NORTH);
        content.add(logScroll, BorderLayout.CENTER);
        setLocationRelativeTo(parent);
    }

    private static Window windowOf(Component parent) {
        return parent == null ? null : SwingUtilities.getWindowAncestor(parent);
    }

    public void append(String line) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(line + System.lineSeparator());
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    public void appendAll(List<String> lines) {
        lines.forEach(this::append);
    }

    public void close() {
        SwingUtilities.invokeLater(this::dispose);
    }
}
