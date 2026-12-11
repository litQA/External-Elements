package net.litqa.externalelements.ui;

import net.litqa.externalelements.ElementIcons;
import net.litqa.externalelements.EntryType;
import net.litqa.externalelements.ExternalEntry;
import net.litqa.externalelements.Injection;
import net.litqa.externalelements.Library;
import net.litqa.externalelements.VersionRow;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.MCreatorDialog;
import net.mcreator.ui.init.L10N;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Management window for one element kind: a list of known elements on the left, the properties of the selected
 * element on the right.
 */
public final class LibraryDialog extends MCreatorDialog {

    private static final Logger LOG = LogManager.getLogger("External Elements");
    private static final Map<String, LibraryDialog> OPEN_DIALOGS = new HashMap<>();

    private final EntryType type;
    private final MCreator mcreator;
    private final DefaultListModel<Row> model = new DefaultListModel<>();
    private final JList<Row> elementList = new JList<>(model);
    private final JTextField displayNameField = new JTextField(22);
    private final JTextField registryNameField = new JTextField(22);
    private final JLabel registryNameHint = new JLabel(" ");
    private final JButton iconButton = new JButton();
    private final JButton resetIconButton = new JButton(L10N.t("plugin.external_elements.button.defaultIcon"));
    private final JButton saveButton = new JButton(L10N.t("plugin.external_elements.button.save"));
    private final JButton deleteButton = new JButton(L10N.t("plugin.external_elements.button.delete"));
    private final JButton advancedToggle = new JButton();
    private final VersionTableModel versionModel = new VersionTableModel();
    private final JTable versionTable = new JTable(versionModel);
    private final JPanel advancedPanel = new JPanel(new BorderLayout(0, 6));
    private final JLabel statusLabel = new JLabel(" ");

    private String editingId;
    private String originalRegistryName = "";
    private String icon;
    private boolean updating;

    public static void open(MCreator mcreator, EntryType type) {
        String key = System.identityHashCode(mcreator) + "|" + type.key();
        LibraryDialog existing = OPEN_DIALOGS.get(key);
        if (existing != null && existing.isDisplayable()) {
            existing.toFront();
            existing.requestFocus();
            return;
        }
        LibraryDialog dialog = new LibraryDialog(mcreator, type);
        OPEN_DIALOGS.put(key, dialog);
        try {
            dialog.setVisible(true);
        } finally {
            OPEN_DIALOGS.remove(key);
        }
    }

    private LibraryDialog(MCreator mcreator, EntryType type) {
        super(mcreator, L10N.t(type.titleTranslationKey()));
        this.type = type;
        this.mcreator = mcreator;

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));
        setContentPane(content);

        content.add(createListPane(), BorderLayout.CENTER);
        content.add(statusLabel, BorderLayout.SOUTH);

        setSize(960, 580);
        setLocationRelativeTo(mcreator);

        registryNameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                refreshRegistryNameHint();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                refreshRegistryNameHint();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                refreshRegistryNameHint();
            }
        });

        Library.get().reload();
        updating = true;
        reloadList(null);
        updating = false;
        startNewEntry();
        elementList.setSelectedIndex(0);
    }

    private JComponent createListPane() {
        elementList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        elementList.setCellRenderer(new RowRenderer());
        elementList.setFixedCellHeight(38);
        // A non-null tooltip text on the list makes Swing ask the renderer for per-row tooltips
        elementList.setToolTipText("");
        elementList.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || updating) {
                return;
            }
            Row row = elementList.getSelectedValue();
            if (row == null) {
                return;
            }
            if (row.isSentinel()) {
                startNewEntry();
            } else {
                editEntry(row.entry());
            }
        });

        JScrollPane scrollPane = new JScrollPane(elementList);
        scrollPane.setBorder(BorderFactory.createTitledBorder(L10N.t("plugin.external_elements.label.elements")));

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, scrollPane, createEditorPane());
        splitPane.setResizeWeight(0.66);
        splitPane.setDividerLocation(0.66);
        splitPane.setContinuousLayout(true);
        splitPane.setBorder(null);
        return splitPane;
    }

    private JComponent createEditorPane() {
        JPanel editor = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;

        addRow(editor, gbc, 0, "plugin.external_elements.field.displayName", displayNameField);
        addRow(editor, gbc, 1, "plugin.external_elements.field.registryName", registryNameField);

        JLabel hint = new JLabel(L10N.t("plugin.external_elements.hint.registryName"));
        hint.setFont(hint.getFont().deriveFont(Font.PLAIN, hint.getFont().getSize2D() - 1f));
        hint.setForeground(new Color(130, 130, 130));
        gbc.gridx = 1;
        gbc.gridy = 2;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        editor.add(hint, gbc);

        registryNameHint.setFont(hint.getFont());
        registryNameHint.setForeground(new Color(168, 132, 32));
        gbc.gridy = 3;
        editor.add(registryNameHint, gbc);

        iconButton.setFocusable(false);
        iconButton.setPreferredSize(new Dimension(42, 42));
        iconButton.setMargin(new Insets(2, 2, 2, 2));
        iconButton.addActionListener(event -> chooseIcon());

        resetIconButton.setFocusable(false);
        resetIconButton.addActionListener(event -> {
            icon = null;
            refreshIcon();
        });

        JPanel iconPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        iconPanel.setOpaque(false);
        iconPanel.add(iconButton);
        iconPanel.add(resetIconButton);
        addRow(editor, gbc, 4, "plugin.external_elements.field.icon", iconPanel);

        advancedToggle.setFocusable(false);
        advancedToggle.addActionListener(event -> toggleAdvanced());
        JComponent advanced = createAdvancedSection();
        advanced.setBorder(BorderFactory.createTitledBorder(L10N.t("plugin.external_elements.label.advanced")));

        JPanel advancedHolder = new JPanel(new BorderLayout(0, 0));
        advancedHolder.setOpaque(false);
        advancedHolder.add(advancedToggle, BorderLayout.NORTH);
        advancedHolder.add(advanced, BorderLayout.CENTER);

        gbc.gridx = 0;
        gbc.gridy = 5;
        gbc.gridwidth = 2;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        editor.add(advancedHolder, gbc);
        advancedPanel.setVisible(false);

        gbc.gridy = 6;
        gbc.weighty = 1;
        gbc.fill = GridBagConstraints.BOTH;
        editor.add(new JLabel(), gbc);

        deleteButton.addActionListener(event -> deleteEntry());
        saveButton.addActionListener(event -> saveEntry());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(deleteButton);
        buttons.add(saveButton);

        JScrollPane scroll = new JScrollPane(editor);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);
        refreshAdvancedTitle();
        return panel;
    }

    /**
     * Version rows: one registry name per loader version.
     */
    private JComponent createAdvancedSection() {
        versionTable.setRowHeight(24);
        versionTable.getTableHeader().setReorderingAllowed(false);
        versionTable.setFillsViewportHeight(true);
        versionTable.getColumnModel().getColumn(0).setPreferredWidth(150);
        versionTable.getColumnModel().getColumn(1).setPreferredWidth(190);
        versionTable.getColumnModel().getColumn(2).setPreferredWidth(240);

        JScrollPane scroll = new JScrollPane(versionTable);
        scroll.setPreferredSize(new Dimension(560, 120));
        scroll.setMinimumSize(new Dimension(320, 90));

        JButton addRow = new JButton(L10N.t("plugin.external_elements.button.addVersion"));
        addRow.setFocusable(false);
        addRow.addActionListener(event -> {
            versionModel.addRow(new VersionRow("", registryNameField.getText(), null));
            int index = versionModel.getRowCount() - 1;
            versionTable.setRowSelectionInterval(index, index);
            versionTable.editCellAt(index, 0);
            versionTable.requestFocusInWindow();
        });

        JButton addCurrent = new JButton(L10N.t("plugin.external_elements.button.currentVersion"));
        addCurrent.setFocusable(false);
        addCurrent.setEnabled(currentGeneratorName() != null);
        addCurrent.addActionListener(event -> {
            String generatorName = currentGeneratorName();
            if (generatorName == null) {
                return;
            }
            versionModel.addRow(new VersionRow(generatorName, registryNameField.getText(), null));
            int index = versionModel.getRowCount() - 1;
            versionTable.setRowSelectionInterval(index, index);
        });

        JButton removeRow = new JButton(L10N.t("plugin.external_elements.button.removeVersion"));
        removeRow.setFocusable(false);
        removeRow.addActionListener(event -> {
            int selected = versionTable.getSelectedRow();
            if (selected >= 0) {
                versionModel.removeRow(selected);
            }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(addRow);
        buttons.add(addCurrent);
        buttons.add(removeRow);

        advancedPanel.add(scroll, BorderLayout.CENTER);
        advancedPanel.add(buttons, BorderLayout.SOUTH);
        return advancedPanel;
    }

    private void toggleAdvanced() {
        advancedPanel.setVisible(!advancedPanel.isVisible());
        refreshAdvancedTitle();
        revalidate();
        repaint();
    }

    private void refreshAdvancedTitle() {
        advancedToggle.setText((advancedPanel.isVisible() ? "\u25be " : "\u25b8 ")
                + L10N.t("plugin.external_elements.label.advanced"));
    }

    private String currentGeneratorName() {
        try {
            if (mcreator == null || mcreator.getWorkspace() == null) {
                return null;
            }
            String name = mcreator.getWorkspace().getGenerator().getGeneratorName();
            return name == null || name.isBlank() ? null : name;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private void addRow(JPanel editor, GridBagConstraints gbc, int row, String labelKey, JComponent component) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.weightx = 0;
        gbc.weighty = 0;
        gbc.fill = GridBagConstraints.NONE;
        editor.add(new JLabel(L10N.t(labelKey)), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        component.setPreferredSize(new Dimension(220, component.getPreferredSize().height));
        editor.add(component, gbc);
    }

    private void reloadList(String selectId) {
        model.clear();
        model.addElement(Row.sentinel());
        for (ExternalEntry entry : Library.get().entries(type)) {
            model.addElement(Row.of(entry));
        }
        int selection = 0;
        if (selectId != null) {
            for (int i = 0; i < model.size(); i++) {
                Row row = model.get(i);
                if (!row.isSentinel() && row.entry().id().equals(selectId)) {
                    selection = i;
                    break;
                }
            }
        }
        elementList.setSelectedIndex(selection);
    }

    private void startNewEntry() {
        editingId = null;
        originalRegistryName = "";
        displayNameField.setText("");
        registryNameField.setText("");
        icon = null;
        versionModel.setRows(List.of());
        refreshIcon();
        refreshRegistryNameHint();
        deleteButton.setEnabled(false);
        setStatus(" ", false);
    }

    private void editEntry(ExternalEntry entry) {
        editingId = entry.id();
        originalRegistryName = entry.registryName();
        displayNameField.setText(entry.displayName());
        registryNameField.setText(entry.registryName());
        icon = entry.icon();
        versionModel.setRows(entry.versions());
        refreshIcon();
        refreshRegistryNameHint();
        deleteButton.setEnabled(true);
        setStatus(" ", false);
    }

    private void refreshRegistryNameHint() {
        boolean edited = editingId != null
                && !ExternalEntry.normalizeRegistryName(registryNameField.getText()).equals(originalRegistryName);
        registryNameHint.setText(edited ? L10N.t("plugin.external_elements.hint.registryNameChanged") : " ");
    }

    private void refreshIcon() {
        iconButton.setIcon(ElementIcons.forIcon(type, icon));
        iconButton.setToolTipText(L10N.t(icon == null || icon.isBlank()
                ? "plugin.external_elements.hint.iconDefault"
                : "plugin.external_elements.hint.iconCustom"));
        resetIconButton.setEnabled(icon != null && !icon.isBlank());
    }

    private void chooseIcon() {
        File file = ElementIcons.chooseFile(this);
        if (file == null) {
            return;
        }
        try {
            icon = ElementIcons.encode(file);
            refreshIcon();
            setStatus(L10N.t("plugin.external_elements.status.iconSet"), false);
        } catch (IOException | RuntimeException exception) {
            LOG.warn("Could not read the picked image {}", file.getAbsolutePath(), exception);
            setStatus(L10N.t("plugin.external_elements.error.image", file.getName()), true);
        }
    }

    private void saveEntry() {
        String displayName = displayNameField.getText().trim();
        String registryName = ExternalEntry.normalizeRegistryName(registryNameField.getText());

        if (displayName.isEmpty()) {
            setStatus(L10N.t("plugin.external_elements.error.displayName"), true);
            return;
        }
        if (!ExternalEntry.isValidRegistryName(registryName)) {
            setStatus(L10N.t("plugin.external_elements.error.registryName"), true);
            return;
        }

        List<VersionRow> versions;
        try {
            versions = collectVersions();
        } catch (IllegalArgumentException exception) {
            setStatus(exception.getMessage(), true);
            return;
        }

        Library library = Library.get();
        if (library.displayNames(type, editingId == null ? "" : editingId).contains(displayName)) {
            setStatus(L10N.t("plugin.external_elements.error.displayNameDuplicate", displayName), true);
            return;
        }
        ExternalEntry occupying = library.findByRegistryName(type, registryName);
        if (occupying != null && !occupying.id().equals(editingId)) {
            String messageKey = editingId == null
                    ? "plugin.external_elements.confirm.duplicateRegistryNew"
                    : "plugin.external_elements.confirm.duplicateRegistryEdit";
            int choice = JOptionPane.showConfirmDialog(this,
                    L10N.t(messageKey, occupying.displayName(), registryName),
                    L10N.t("plugin.external_elements.confirm.titleRegistry"), JOptionPane.YES_NO_OPTION);
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }

        String id = editingId == null ? library.newId() : editingId;
        try {
            library.upsert(new ExternalEntry(id, type, registryName, displayName, icon,
                    editingId == null ? null : library.findById(editingId).englishName(), versions));
            library.save();
        } catch (IOException exception) {
            LOG.error("Failed to write the external element library", exception);
            setStatus(L10N.t("plugin.external_elements.error.write"), true);
            return;
        }

        Injection.refresh();
        editingId = id;
        originalRegistryName = registryName;
        deleteButton.setEnabled(true);
        updating = true;
        reloadList(id);
        updating = false;
        refreshRegistryNameHint();
        setStatus(L10N.t("plugin.external_elements.status.saved"), false);
    }

    /**
     * Reads the version rows of the table, dropping completely empty ones and rejecting duplicates or bad values.
     */
    private List<VersionRow> collectVersions() {
        List<VersionRow> rows = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < versionModel.getRowCount(); i++) {
            VersionRow row = versionModel.row(i);
            String key = VersionRow.normalizeKey(row.key());
            String registryName = ExternalEntry.normalizeRegistryName(row.registryName());
            if (key.isEmpty() && registryName.isEmpty()) {
                continue;
            }
            if (!VersionRow.isValidKey(key)) {
                throw new IllegalArgumentException(
                        L10N.t("plugin.external_elements.error.versionKey", String.valueOf(i + 1)));
            }
            if (!ExternalEntry.isValidRegistryName(registryName)) {
                throw new IllegalArgumentException(
                        L10N.t("plugin.external_elements.error.versionRegistryName", key));
            }
            if (!keys.add(key)) {
                throw new IllegalArgumentException(L10N.t("plugin.external_elements.error.versionKeyDuplicate", key));
            }
            rows.add(new VersionRow(key, registryName, row.javaCode()));
        }
        return rows;
    }

    private void deleteEntry() {
        if (editingId == null) {
            return;
        }
        ExternalEntry entry = Library.get().findById(editingId);
        String label = entry == null ? editingId : entry.displayName();
        int choice = JOptionPane.showConfirmDialog(this,
                L10N.t("plugin.external_elements.confirm.delete", label),
                L10N.t("plugin.external_elements.confirm.title"), JOptionPane.YES_NO_OPTION);
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        Library library = Library.get();
        library.removeById(editingId);
        try {
            library.save();
        } catch (IOException exception) {
            LOG.error("Failed to write the external element library", exception);
            setStatus(L10N.t("plugin.external_elements.error.write"), true);
            return;
        }
        Injection.refresh();
        editingId = null;
        updating = true;
        reloadList(null);
        updating = false;
        elementList.setSelectedIndex(0);
        startNewEntry();
        setStatus(L10N.t("plugin.external_elements.status.deleted"), false);
    }

    private void setStatus(String message, boolean error) {
        statusLabel.setText(message);
        statusLabel.setForeground(error ? new Color(196, 48, 48) : new Color(96, 96, 96));
    }

    /**
     * One line of the element list; the first line is always the "add new element" action.
     */
    private record Row(ExternalEntry entry) {

        static Row sentinel() {
            return new Row(null);
        }

        static Row of(ExternalEntry entry) {
            return new Row(entry);
        }

        boolean isSentinel() {
            return entry == null;
        }
    }

    private final class RowRenderer extends JLabel implements ListCellRenderer<Row> {

        private RowRenderer() {
            setOpaque(true);
            setBorder(new EmptyBorder(4, 8, 4, 8));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Row> list, Row value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            setOpaque(true);
            setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
            setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
            if (value == null) {
                setText("");
                setIcon(null);
                setToolTipText(null);
                return this;
            }
            if (value.isSentinel()) {
                setText(L10N.t("plugin.external_elements.list.newEntry"));
                setIcon(null);
                setFont(getFont().deriveFont(Font.BOLD));
                setToolTipText(null);
            } else {
                setText(value.entry().displayName());
                setIcon(ElementIcons.forEntry(value.entry()));
                setFont(getFont().deriveFont(Font.PLAIN));
                setToolTipText(value.entry().registryName());
            }
            return this;
        }
    }

    /**
     * Editable list of version rows backing the advanced table.
     */
    private static final class VersionTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"loader-mcVersion", "registry name", "java"};

        private final List<VersionRow> rows = new ArrayList<>();

        void setRows(List<VersionRow> values) {
            rows.clear();
            rows.addAll(values);
            fireTableDataChanged();
        }

        void addRow(VersionRow row) {
            rows.add(row);
            fireTableRowsInserted(rows.size() - 1, rows.size() - 1);
        }

        void removeRow(int index) {
            rows.remove(index);
            fireTableRowsDeleted(index, index);
        }

        VersionRow row(int index) {
            return rows.get(index);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            VersionRow row = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> row.key();
                case 1 -> row.registryName();
                default -> row.javaCode() == null ? "" : row.javaCode();
            };
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            VersionRow row = rows.get(rowIndex);
            String text = value == null ? "" : value.toString();
            rows.set(rowIndex, switch (columnIndex) {
                case 0 -> new VersionRow(text, row.registryName(), row.javaCode());
                case 1 -> new VersionRow(row.key(), text, row.javaCode());
                default -> new VersionRow(row.key(), row.registryName(), text);
            });
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }
}
