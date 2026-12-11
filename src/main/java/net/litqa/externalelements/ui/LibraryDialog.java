package net.litqa.externalelements.ui;

import com.formdev.flatlaf.util.SystemFileChooser;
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
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Management window for one element kind: a tile grid of known elements on the left, the properties of the selected
 * element on the right.
 */
public final class LibraryDialog extends MCreatorDialog {

    private static final Logger LOG = LogManager.getLogger("External Elements");
    private static final Map<String, LibraryDialog> OPEN_DIALOGS = new HashMap<>();
    private static final Set<String> OPENING = new HashSet<>();
    private static final int TILE_GAP = 8;
    private static final int TILE_MIN_WIDTH = 140;
    private static final int MAX_COLUMNS = 3;

    private final EntryType type;
    private final MCreator mcreator;
    private final JTextField searchField = new JTextField(14);
    private final JPanel tilePanel = new JPanel();
    private final JPanel tileHolder = new JPanel(new BorderLayout());
    private final JScrollPane tileScroll = new JScrollPane(tileHolder);
    private final JLabel emptyLabel = new JLabel(L10N.t("plugin.external_elements.search.empty"));
    private final List<Tile> tiles = new ArrayList<>();
    private final JTextField displayNameField = new JTextField(22);
    private final JTextField registryNameField = new JTextField(22);
    private final JLabel registryNameHint = new JLabel(" ");
    private final JButton iconButton = new JButton();
    private final JButton resetIconButton = new JButton(L10N.t("plugin.external_elements.button.defaultIcon"));
    private final JButton saveButton = new JButton(L10N.t("plugin.external_elements.button.save"));
    private final JButton deleteButton = new JButton(L10N.t("plugin.external_elements.button.delete"));
    private final JButton importButton = new JButton(L10N.t("plugin.external_elements.button.importJar"));
    private final JButton deleteCheckedButton = new JButton();
    private final Set<String> checked = new LinkedHashSet<>();
    private int anchorIndex = -1;
    private final JButton advancedToggle = new JButton();
    private final VersionTableModel versionModel = new VersionTableModel();
    private final JTable versionTable = new JTable(versionModel);
    private final JPanel advancedPanel = new JPanel(new BorderLayout(0, 6));
    private final JLabel statusLabel = new JLabel(" ");

    private Tile selectedTile;
    private String editingId;
    private String originalRegistryName = "";
    private String icon;

    public static void open(MCreator mcreator, EntryType type) {
        String key = System.identityHashCode(mcreator) + "|" + type.key();
        LibraryDialog existing = OPEN_DIALOGS.get(key);
        if (existing != null && existing.isDisplayable()) {
            existing.toFront();
            existing.requestFocus();
            return;
        }
        if (!OPENING.add(key)) {
            return;
        }
        // Reading the library and decoding every icon takes a moment with many elements, so it runs behind a progress
        // window instead of freezing the workspace.
        ProgressWindow progress = new ProgressWindow(mcreator, L10N.t(type.titleTranslationKey()));
        progress.append(L10N.t("plugin.external_elements.progress.loading"));
        progress.setVisible(true);
        new SwingWorker<List<ExternalEntry>, String>() {
            @Override
            protected List<ExternalEntry> doInBackground() {
                Library.get().reload();
                List<ExternalEntry> entries = Library.get().entries(type);
                publish(L10N.t("plugin.external_elements.progress.icons", String.valueOf(entries.size())));
                for (ExternalEntry entry : entries) {
                    ElementIcons.forEntry(entry);
                }
                return entries;
            }

            @Override
            protected void process(List<String> lines) {
                progress.appendAll(lines);
            }

            @Override
            protected void done() {
                List<ExternalEntry> entries;
                try {
                    entries = get();
                } catch (Exception exception) {
                    LOG.warn("The external element library could not be prepared", exception);
                    entries = Library.get().entries(type);
                }
                progress.append(L10N.t("plugin.external_elements.progress.ready", String.valueOf(entries.size())));
                progress.close();
                OPENING.remove(key);
                LibraryDialog dialog = new LibraryDialog(mcreator, type);
                OPEN_DIALOGS.put(key, dialog);
                try {
                    dialog.setVisible(true);
                } finally {
                    OPEN_DIALOGS.remove(key);
                }
            }
        }.execute();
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

        setSize(1040, 640);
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
        startNewEntry();
        rebuildTiles(null);
    }

    private JComponent createListPane() {
        searchField.setToolTipText(L10N.t("plugin.external_elements.search.hint"));
        searchField.putClientProperty("JTextField.placeholderText",
                L10N.t("plugin.external_elements.search.hint"));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                rebuildTiles(selectedTile == null || selectedTile.entry == null ? null : selectedTile.entry.id());
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                rebuildTiles(selectedTile == null || selectedTile.entry == null ? null : selectedTile.entry.id());
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                rebuildTiles(selectedTile == null || selectedTile.entry == null ? null : selectedTile.entry.id());
            }
        });

        JButton clearSearch = new JButton("\u2715");
        clearSearch.setFocusable(false);
        clearSearch.setMargin(new Insets(2, 6, 2, 6));
        clearSearch.setToolTipText(L10N.t("plugin.external_elements.search.clear"));
        clearSearch.addActionListener(event -> searchField.setText(""));

        JPanel searchRow = new JPanel(new BorderLayout(4, 0));
        searchRow.setOpaque(false);
        searchRow.add(searchField, BorderLayout.CENTER);
        searchRow.add(clearSearch, BorderLayout.EAST);

        tilePanel.setLayout(new GridLayout(0, MAX_COLUMNS, TILE_GAP, TILE_GAP));
        tilePanel.setOpaque(false);

        JPanel gridHolder = new JPanel(new BorderLayout(0, TILE_GAP));
        gridHolder.setOpaque(false);
        gridHolder.add(tilePanel, BorderLayout.NORTH);

        emptyLabel.setForeground(new Color(140, 140, 140));
        emptyLabel.setBorder(new EmptyBorder(12, 4, 4, 4));
        emptyLabel.setVisible(false);
        gridHolder.add(emptyLabel, BorderLayout.CENTER);

        tileHolder.setOpaque(false);
        tileHolder.add(gridHolder, BorderLayout.NORTH);

        tileScroll.setBorder(BorderFactory.createTitledBorder(L10N.t("plugin.external_elements.label.elements")));
        tileScroll.getVerticalScrollBar().setUnitIncrement(16);
        tileScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                updateColumns();
            }
        });

        JPanel left = new JPanel(new BorderLayout(0, 6));
        left.setOpaque(false);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(searchRow, BorderLayout.NORTH);

        importButton.setFocusable(false);
        importButton.setToolTipText(L10N.t("plugin.external_elements.import.hint"));
        importButton.setEnabled(currentGeneratorName() != null);
        importButton.addActionListener(event -> importFromJar());
        deleteCheckedButton.setFocusable(false);
        deleteCheckedButton.addActionListener(event -> deleteChecked());
        deleteCheckedButton.setVisible(false);
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actionRow.setOpaque(false);
        actionRow.add(importButton);
        actionRow.add(javax.swing.Box.createHorizontalStrut(6));
        actionRow.add(deleteCheckedButton);
        top.add(actionRow, BorderLayout.SOUTH);

        left.add(top, BorderLayout.NORTH);
        left.add(tileScroll, BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, createEditorPane());
        splitPane.setResizeWeight(0.66);
        splitPane.setDividerLocation(0.66);
        splitPane.setContinuousLayout(true);
        splitPane.setBorder(null);
        return splitPane;
    }

    private void updateColumns() {
        int available = tileScroll.getViewport().getWidth();
        if (available <= 0) {
            return;
        }
        int columns = Math.max(2, Math.min(MAX_COLUMNS, available / TILE_MIN_WIDTH));
        if (tilePanel.getComponentCount() > 0 && ((GridLayout) tilePanel.getLayout()).getColumns() == columns) {
            return;
        }
        ((GridLayout) tilePanel.getLayout()).setColumns(columns);
        tilePanel.revalidate();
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
        versionTable.getColumnModel().getColumn(0).setPreferredWidth(170);
        versionTable.getColumnModel().getColumn(1).setPreferredWidth(280);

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

        advancedPanel.setOpaque(false);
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

    /**
     * Rebuilds the tile grid, keeping the first tile as the "add new element" action.
     */
    private void rebuildTiles(String selectId) {
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<ExternalEntry> entries = Library.get().entries(type);
        Set<String> known = new HashSet<>();
        for (ExternalEntry entry : entries) {
            known.add(entry.id());
        }
        checked.retainAll(known);
        tiles.clear();
        tilePanel.removeAll();

        Tile addTile = new Tile(null);
        tiles.add(addTile);
        tilePanel.add(addTile);

        int matches = 0;
        for (ExternalEntry entry : entries) {
            if (!matches(entry, query)) {
                continue;
            }
            Tile tile = new Tile(entry);
            tiles.add(tile);
            tilePanel.add(tile);
            matches++;
        }

        emptyLabel.setVisible(matches == 0 && !query.isEmpty());

        Tile target = addTile;
        if (selectId != null) {
            for (Tile tile : tiles) {
                if (tile.entry != null && tile.entry.id().equals(selectId)) {
                    target = tile;
                    break;
                }
            }
        }
        selectTile(target);
        updateColumns();
        refreshDeleteChecked();
        tilePanel.revalidate();
        tilePanel.repaint();
    }

    private void refreshDeleteChecked() {
        int count = checked.size();
        deleteCheckedButton.setVisible(count > 0);
        deleteCheckedButton.setText(count == 0
                ? L10N.t("plugin.external_elements.button.deleteChecked")
                : L10N.t("plugin.external_elements.button.deleteCheckedCount", String.valueOf(count)));
    }

    /**
     * Removes every tile that was ticked, after one confirmation for the whole selection.
     */
    private void deleteChecked() {
        if (checked.isEmpty()) {
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                L10N.t("plugin.external_elements.confirm.deleteChecked", String.valueOf(checked.size())),
                L10N.t("plugin.external_elements.confirm.title"), JOptionPane.YES_NO_OPTION);
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        Library library = Library.get();
        int removed = 0;
        for (String id : new ArrayList<>(checked)) {
            if (library.removeById(id)) {
                removed++;
            }
        }
        checked.clear();
        anchorIndex = -1;
        try {
            library.save();
        } catch (IOException exception) {
            LOG.error("Failed to write the external element library", exception);
            setStatus(L10N.t("plugin.external_elements.error.write"), true);
            return;
        }
        Injection.refresh();
        if (editingId != null && library.findById(editingId) == null) {
            startNewEntry();
        }
        rebuildTiles(null);
        setStatus(L10N.t("plugin.external_elements.status.deletedMany", String.valueOf(removed)), false);
    }

    private static boolean matches(ExternalEntry entry, String query) {
        if (query.isEmpty()) {
            return true;
        }
        return entry.displayName().toLowerCase(Locale.ROOT).contains(query)
                || entry.registryName().toLowerCase(Locale.ROOT).contains(query);
    }

    private void selectTile(Tile tile) {
        if (tile == null) {
            return;
        }
        if (selectedTile != null) {
            selectedTile.setSelected(false);
        }
        selectedTile = tile;
        tile.setSelected(true);
        tile.requestFocusInWindow();
        if (tile.entry == null) {
            startNewEntry();
        } else {
            editEntry(tile.entry);
        }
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

    private void importFromJar() {
        String generatorName = currentGeneratorName();
        if (generatorName == null) {
            setStatus(L10N.t("plugin.external_elements.error.importNeedsWorkspace"), true);
            return;
        }
        File jar = chooseJar();
        if (jar == null) {
            return;
        }
        String keepId = selectedTile == null || selectedTile.entry == null ? null : selectedTile.entry.id();
        JarImportDialog.open(this, type, generatorName, jar, () -> rebuildTiles(keepId));
        setStatus(L10N.t("plugin.external_elements.status.imported"), false);
    }

    private File chooseJar() {
        SystemFileChooser.FileNameExtensionFilter filter = new SystemFileChooser.FileNameExtensionFilter(
                L10N.t("plugin.external_elements.import.filter"), "jar");
        try {
            SystemFileChooser chooser = new SystemFileChooser();
            chooser.setDialogType(SystemFileChooser.OPEN_DIALOG);
            chooser.setDialogTitle(L10N.t("plugin.external_elements.import.chooseFile"));
            chooser.setAcceptAllFileFilterUsed(false);
            chooser.setFileFilter(filter);
            return chooser.showOpenDialog(this) == SystemFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
        } catch (LinkageError | RuntimeException exception) {
            LOG.warn("Native file dialog unavailable, using the Swing dialog", exception);
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(L10N.t("plugin.external_elements.import.chooseFile"));
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(L10N.t("plugin.external_elements.import.filter"), "jar"));
        return chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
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
        rebuildTiles(id);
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
        startNewEntry();
        rebuildTiles(null);
        setStatus(L10N.t("plugin.external_elements.status.deleted"), false);
    }

    private void setStatus(String message, boolean error) {
        statusLabel.setText(message);
        statusLabel.setForeground(error ? new Color(196, 48, 48) : new Color(96, 96, 96));
    }

    /**
     * One tile of the element grid; a tile without an entry is the "add new element" action.
     */
    private final class Tile extends JPanel {

        private final ExternalEntry entry;
        private final JLabel nameLabel = new JLabel();
        private final JCheckBox check = new JCheckBox();
        private boolean selected;
        private boolean syncing;

        private Tile(ExternalEntry entry) {
            this.entry = entry;
            setLayout(new BorderLayout(6, 2));
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            if (entry == null) {
                nameLabel.setText("\uff0b " + L10N.t("plugin.external_elements.list.newEntry"));
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD));
                nameLabel.setHorizontalAlignment(JLabel.CENTER);
                nameLabel.setToolTipText(null);
                add(nameLabel, BorderLayout.CENTER);
            } else {
                JLabel iconLabel = new JLabel(ElementIcons.forEntry(entry));
                iconLabel.setPreferredSize(new Dimension(32, 32));
                add(iconLabel, BorderLayout.WEST);

                nameLabel.setText(abbreviate(entry.displayName(), 18));
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.PLAIN));
                add(nameLabel, BorderLayout.CENTER);
                setToolTipText(entry.registryName());

                check.setOpaque(false);
                check.setFocusable(false);
                check.setToolTipText(L10N.t("plugin.external_elements.hint.checkToDelete"));
                check.setSelected(checked.contains(entry.id()));
                check.addActionListener(event -> toggleChecked(
                        (event.getModifiers() & java.awt.event.ActionEvent.SHIFT_MASK) != 0));
                add(check, BorderLayout.EAST);
            }

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    selectTile(Tile.this);
                }

                @Override
                public void mouseEntered(MouseEvent event) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    if (!selected) {
                        setBorder(tileBorder(hoverColor()));
                    }
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    if (!selected) {
                        setBorder(tileBorder(idleColor()));
                    }
                }
            };
            addMouseListener(mouse);
            nameLabel.addMouseListener(mouse);

            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) {
                        selectTile(Tile.this);
                    }
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent event) {
                    if (!selected) {
                        setBorder(tileBorder(hoverColor()));
                    }
                }

                @Override
                public void focusLost(FocusEvent event) {
                    if (!selected) {
                        setBorder(tileBorder(idleColor()));
                    }
                }
            });

            setBorder(tileBorder(idleColor()));
            setPreferredSize(new Dimension(TILE_MIN_WIDTH, 52));
        }

        private void setSelected(boolean value) {
            selected = value;
            setBorder(tileBorder(value ? accentColor() : idleColor()));
            setOpaque(value);
            repaint();
        }

        /**
         * Marks this tile and, with shift pressed, everything between it and the last tile that was checked.
         */
        private void toggleChecked(boolean range) {
            if (entry == null || syncing) {
                return;
            }
            int index = tiles.indexOf(this);
            if (range && anchorIndex >= 0 && index >= 0 && anchorIndex != index) {
                boolean value = check.isSelected();
                int from = Math.min(anchorIndex, index);
                int to = Math.max(anchorIndex, index);
                for (int i = from; i <= to; i++) {
                    ExternalEntry ranged = tiles.get(i).entry;
                    if (ranged == null) {
                        continue;
                    }
                    if (value) {
                        checked.add(ranged.id());
                    } else {
                        checked.remove(ranged.id());
                    }
                    tiles.get(i).syncCheck();
                }
            } else {
                if (check.isSelected()) {
                    checked.add(entry.id());
                } else {
                    checked.remove(entry.id());
                }
                anchorIndex = index;
            }
            refreshDeleteChecked();
        }

        private void syncCheck() {
            if (entry == null) {
                return;
            }
            syncing = true;
            check.setSelected(checked.contains(entry.id()));
            syncing = false;
        }
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max - 1) + "\u2026";
    }

    private static Color idleColor() {
        Color base = UIManager.getColor("Component.borderColor");
        return base == null ? new Color(120, 120, 120) : base;
    }

    private static Color hoverColor() {
        Color base = UIManager.getColor("Component.focusColor");
        return base == null ? new Color(90, 140, 220) : base;
    }

    private static Color accentColor() {
        Color base = UIManager.getColor("Component.accentColor");
        return base == null ? new Color(60, 120, 210) : base;
    }

    private static javax.swing.border.Border tileBorder(Color color) {
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(color),
                new EmptyBorder(7, 8, 7, 8));
    }

    /**
     * Editable list of version rows backing the advanced table.
     */
    private static final class VersionTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"generator", "registry name"};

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
                default -> row.registryName();
            };
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            VersionRow row = rows.get(rowIndex);
            String text = value == null ? "" : value.toString();
            rows.set(rowIndex, switch (columnIndex) {
                case 0 -> new VersionRow(text, row.registryName(), row.javaCode());
                default -> new VersionRow(row.key(), text, row.javaCode());
            });
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }
}
