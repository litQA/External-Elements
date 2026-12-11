package net.litqa.externalelements;

import net.litqa.externalelements.ui.LibraryDialog;
import net.mcreator.plugin.JavaPlugin;
import net.mcreator.plugin.Plugin;
import net.mcreator.plugin.events.workspace.MCreatorLoadedEvent;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Entry point of the external element plugin.
 * <p>
 * The plugin adds a menu to every opened workspace from which the external element library of each supported
 * kind can be managed.
 */
public final class ExternalElementsPlugin extends JavaPlugin {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private final Set<MCreator> menuInstalled = Collections.newSetFromMap(new WeakHashMap<>());

    public ExternalElementsPlugin(Plugin plugin) {
        super(plugin);

        // Generators are only guaranteed to be registered once a workspace is opened, and 2026.1 has no
        // "fully loaded" event, so the library is applied on every workspace load.
        addListener(MCreatorLoadedEvent.class, event -> {
            try {
                Injection.refresh();
            } catch (RuntimeException exception) {
                LOG.error("Failed to apply the external element library to this workspace", exception);
            }
            try {
                MappingProbe.run(event.getMCreator().getWorkspace());
            } catch (RuntimeException exception) {
                LOG.warn("Mapping probe failed", exception);
            }
            installMenu(event.getMCreator());
        });

        LOG.info("External Elements plugin loaded");
    }

    private void installMenu(MCreator mcreator) {
        if (mcreator == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                if (!menuInstalled.add(mcreator)) {
                    return;
                }
                JMenu menu = new JMenu(L10N.t("plugin.external_elements.menu.root"));
                for (EntryType type : EntryType.values()) {
                    JMenuItem item = new JMenuItem(L10N.t(type.menuTranslationKey()));
                    item.addActionListener(event -> LibraryDialog.open(mcreator, type));
                    menu.add(item);
                }
                mcreator.getMainMenuBar().add(menu);
            } catch (RuntimeException exception) {
                LOG.error("Failed to add the external element menu", exception);
            }
        });
    }
}
