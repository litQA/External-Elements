package net.litqa.externalelements.ui;

import net.litqa.externalelements.EntryType;
import net.litqa.externalelements.ExternalEntry;
import net.litqa.externalelements.Injection;
import net.litqa.externalelements.JarScanner;
import net.litqa.externalelements.Library;
import net.litqa.externalelements.VersionRow;
import net.mcreator.ui.init.L10N;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Scans a mod jar and lets the user pick which of its elements to write into the library.
 *
 * <p>The window first shows the scan progress and log, then switches to the result table. Nothing is written until the
 * user confirms, and every row starts unselected.
 */
public final class JarImportDialog extends JDialog {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private final EntryType type;
    private final String generatorName;
    private final Runnable onImported;
    private final JTextArea logArea = new JTextArea(14, 70);
    private final JProgressBar progressBar = new JProgressBar();
    private JarScanner.Result result;

    private JarImportDialog(Window owner, EntryType type, String generatorName, Runnable onImported) {
        super(owner, L10N.t("plugin.external_elements.import.title"), Dialog.ModalityType.APPLICATION_MODAL);
        this.type = type;
        this.generatorName = generatorName;
        this.onImported = onImported;
    }

    public static void open(Component parent, EntryType type, String generatorName, File jar, Runnable onImported) {
        JarImportDialog dialog = new JarImportDialog(SwingUtilities.getWindowAncestor(parent), type, generatorName,
                onImported);
        dialog.startScan(jar);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private void startScan(File jar) {
        setSize(720, 460);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(new EmptyBorder(12, 12, 12, 12));
        setContentPane(content);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder(L10N.t("plugin.external_elements.import.log")));

        progressBar.setIndeterminate(true);
        content.add(progressBar, BorderLayout.NORTH);
        content.add(logScroll, BorderLayout.CENTER);

        SwingWorker<JarScanner.Result, String> worker = new SwingWorker<>() {
            @Override
            protected JarScanner.Result doInBackground() throws Exception {
                return JarScanner.scan(jar, line -> publish(line));
            }

            @Override
            protected void process(List<String> lines) {
                lines.forEach(JarImportDialog.this::appendLog);
            }

            @Override
            protected void done() {
                try {
                    result = get();
                    showResults();
                } catch (Exception exception) {
                    LOG.error("Could not scan {}", jar.getAbsolutePath(), exception);
                    appendLog(L10N.t("plugin.external_elements.import.failed", String.valueOf(exception.getMessage())));
                    progressBar.setIndeterminate(false);
                }
            }
        };
        worker.execute();
    }

    private void appendLog(String line) {
        logArea.append(line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void showResults() {
        progressBar.setIndeterminate(false);
        progressBar.setVisible(false);

        ImportModel tableModel = new ImportModel(result.candidates(), type, generatorName);
        JTable table = new JTable(tableModel);
        table.setRowHeight(26);
        table.getTableHeader().setReorderingAllowed(false);
        TableColumn selected = table.getColumnModel().getColumn(0);
        selected.setMaxWidth(34);
        selected.setMinWidth(34);

        JComboBox<Action> actions = new JComboBox<>(Action.values());
        actions.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setText(value instanceof Action action ? action.label() : "");
                return this;
            }
        });
        table.getColumnModel().getColumn(5).setCellEditor(new DefaultCellEditor(actions));
        installActionHeader(table, tableModel);

        JPanel tablePanel = new JPanel(new BorderLayout(0, 6));
        tablePanel.add(new JScrollPane(table), BorderLayout.CENTER);

        JLabel summary = new JLabel(L10N.t("plugin.external_elements.import.summary",
                result.modName(), String.valueOf(result.candidates().size())));
        tablePanel.add(summary, BorderLayout.NORTH);

        JButton selectAll = new JButton(L10N.t("plugin.external_elements.import.selectAll"));
        selectAll.setFocusable(false);
        selectAll.addActionListener(event -> tableModel.selectAll(true));
        JButton selectNone = new JButton(L10N.t("plugin.external_elements.import.selectNone"));
        selectNone.setFocusable(false);
        selectNone.addActionListener(event -> tableModel.selectAll(false));

        JButton cancel = new JButton(L10N.t("plugin.external_elements.import.cancel"));
        cancel.setFocusable(false);
        cancel.addActionListener(event -> dispose());
        JButton confirm = new JButton(L10N.t("plugin.external_elements.import.confirm"));
        confirm.setFocusable(false);
        confirm.addActionListener(event -> apply(tableModel));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(selectAll);
        left.add(selectNone);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(cancel);
        right.add(confirm);

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(new EmptyBorder(12, 12, 12, 12));
        content.add(tablePanel, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(1000, 560);
        setLocationRelativeTo(getOwner());
        revalidate();
        repaint();
    }

    /**
     * Makes the action header a dropdown that applies one action to every row, instead of setting rows one by one.
     */
    private void installActionHeader(JTable table, ImportModel model) {
        javax.swing.table.JTableHeader header = table.getTableHeader();
        table.getColumnModel().getColumn(5)
                .setHeaderValue(L10N.t("plugin.external_elements.import.column.action") + " \u25be");
        header.setToolTipText(L10N.t("plugin.external_elements.import.action.headerHint"));
        header.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent event) {
                int column = header.columnAtPoint(event.getPoint());
                if (column != 5) {
                    return;
                }
                javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
                for (Action action : Action.values()) {
                    javax.swing.JMenuItem item = new javax.swing.JMenuItem(action.label());
                    item.addActionListener(chosen -> model.applyActionToAll(action));
                    menu.add(item);
                }
                menu.show(header, event.getX(), event.getY() + 4);
            }
        });
    }

    private void apply(ImportModel model) {
        Library library = Library.get();
        int imported = 0;
        int updated = 0;
        for (int i = 0; i < model.getRowCount(); i++) {
            ImportRow row = model.row(i);
            if (!row.selected || row.action == Action.SKIP) {
                continue;
            }
            String displayName = defaultDisplayName(row.candidate);
            // An element that is not in the library yet cannot be updated, so every action but skip creates it.
            Action action = row.existing == null && row.action != Action.SKIP ? Action.CREATE : row.action;
            switch (action) {
                case CREATE -> {
                    library.upsert(new ExternalEntry(library.newId(), type, row.candidate.registryName(), displayName,
                            row.candidate.icon(), row.candidate.englishName(),
                            List.of(new VersionRow(generatorName, row.candidate.registryName(), null))));
                    imported++;
                }
                case UPDATE -> {
                    ExternalEntry existing = row.existing;
                    if (existing == null) {
                        continue;
                    }
                    library.upsert(new ExternalEntry(existing.id(), type, existing.registryName(), existing.displayName(),
                            row.candidate.icon() == null ? existing.icon() : row.candidate.icon(),
                            row.candidate.englishName(), existing.versions()));
                    updated++;
                }
                case ADD_VERSION -> {
                    ExternalEntry existing = row.existing;
                    if (existing == null) {
                        continue;
                    }
                    List<VersionRow> versions = new ArrayList<>(existing.versions());
                    versions.removeIf(version -> version.key().equalsIgnoreCase(generatorName));
                    versions.add(new VersionRow(generatorName, row.candidate.registryName(), null));
                    library.upsert(new ExternalEntry(existing.id(), type, existing.registryName(), existing.displayName(),
                            existing.icon(), existing.englishName(), versions));
                    updated++;
                }
                default -> {
                }
            }
        }
        try {
            library.save();
        } catch (IOException exception) {
            LOG.error("Failed to write the external element library", exception);
            return;
        }
        Injection.refresh();
        LOG.info("Imported {} element(s), updated {} from {}", imported, updated, result.modName());
        dispose();
        if (onImported != null) {
            onImported.run();
        }
    }

    private String defaultDisplayName(JarScanner.Candidate candidate) {
        String base = candidate.englishName() == null || candidate.englishName().isBlank()
                ? ExternalEntry.pathOf(candidate.registryName())
                : candidate.englishName();
        return result.modName() + "\u00b7" + base;
    }

    /**
     * What happens to a row when the user confirms.
     */
    private enum Action {
        SKIP("plugin.external_elements.import.action.skip"),
        CREATE("plugin.external_elements.import.action.create"),
        UPDATE("plugin.external_elements.import.action.update"),
        ADD_VERSION("plugin.external_elements.import.action.addVersion");

        private final String translationKey;

        Action(String translationKey) {
            this.translationKey = translationKey;
        }

        String label() {
            return L10N.t(translationKey);
        }
    }

    private static final class ImportRow {

        private final JarScanner.Candidate candidate;
        private final String status;
        private final ExternalEntry existing;
        private boolean selected;
        private Action action;

        private ImportRow(JarScanner.Candidate candidate, String status, ExternalEntry existing, Action action) {
            this.candidate = candidate;
            this.status = status;
            this.existing = existing;
            this.action = action;
        }
    }

    private static final class ImportModel extends AbstractTableModel {

        private final List<ImportRow> rows = new ArrayList<>();

        private ImportModel(List<JarScanner.Candidate> candidates, EntryType type, String generatorName) {
            Library library = Library.get();
            for (JarScanner.Candidate candidate : candidates) {
                if (candidate.type() != type) {
                    continue;
                }
                ExternalEntry byRegistry = library.findByRegistryName(type, candidate.registryName());
                ExternalEntry byVersion = library.findByResolvedName(type, generatorName, candidate.registryName());
                if (byRegistry != null && byRegistry.registryName().equals(candidate.registryName())) {
                    rows.add(new ImportRow(candidate, L10N.t("plugin.external_elements.import.status.sameRegistry"),
                            byRegistry, Action.SKIP));
                } else if (byVersion != null) {
                    rows.add(new ImportRow(candidate, L10N.t("plugin.external_elements.import.status.sameVersion"),
                            byVersion, Action.SKIP));
                } else {
                    rows.add(new ImportRow(candidate, L10N.t("plugin.external_elements.import.status.new"),
                            null, Action.CREATE));
                }
            }
        }

        private ImportRow row(int index) {
            return rows.get(index);
        }

        private void selectAll(boolean value) {
            rows.forEach(row -> row.selected = value);
            fireTableDataChanged();
        }

        /**
         * Sets the action of every row at once, which is what the dropdown in the action header does.
         */
        private void applyActionToAll(Action action) {
            rows.forEach(row -> row.action = action);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 6;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> "";
                case 1 -> L10N.t("plugin.external_elements.import.column.type");
                case 2 -> L10N.t("plugin.external_elements.import.column.name");
                case 3 -> L10N.t("plugin.external_elements.import.column.registryName");
                case 4 -> L10N.t("plugin.external_elements.import.column.status");
                default -> L10N.t("plugin.external_elements.import.column.action");
            };
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0 || columnIndex == 5;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ImportRow row = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> row.selected;
                case 1 -> row.candidate.type().key();
                case 2 -> row.candidate.englishName() == null || row.candidate.englishName().isBlank()
                        ? ExternalEntry.pathOf(row.candidate.registryName()) : row.candidate.englishName();
                case 3 -> row.candidate.registryName();
                case 4 -> row.status;
                default -> row.action;
            };
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            ImportRow row = rows.get(rowIndex);
            if (columnIndex == 0) {
                row.selected = Boolean.TRUE.equals(value);
            } else if (columnIndex == 5 && value instanceof Action action) {
                row.action = action;
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }
}
