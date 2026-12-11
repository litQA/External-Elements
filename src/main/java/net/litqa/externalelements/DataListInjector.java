package net.litqa.externalelements;

import net.mcreator.generator.GeneratorConfiguration;
import net.mcreator.minecraft.DataListEntry;
import net.mcreator.minecraft.DataListLoader;
import net.mcreator.minecraft.MCItem;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Constructor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Injects the external elements into the MCreator data lists so that every selector of every open workspace
 * can offer them.
 */
public final class DataListInjector {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private static Constructor<DataListEntry> entryConstructor;
    private static boolean constructorUnavailable;

    private DataListInjector() {
    }

    /**
     * Replaces the entries this plugin owns in all data lists with the given set. Elements are only marked as
     * supported for the generators that reported a matching mapping table.
     */
    public static void sync(Map<EntryType, Set<GeneratorConfiguration>> supported, List<ExternalEntry> entries) {
        Map<String, LinkedHashMap<String, DataListEntry>> cache = DataListLoader.getCache();

        for (EntryType type : EntryType.values()) {
            LinkedHashMap<String, DataListEntry> list = cache.get(type.dataListKey());
            if (list != null) {
                removeOwnEntries(list, type);
            }
        }

        for (ExternalEntry entry : entries) {
            DataListEntry dataListEntry = create(entry);
            if (dataListEntry == null) {
                continue;
            }
            for (GeneratorConfiguration configuration : supported.getOrDefault(entry.type(), Set.of())) {
                dataListEntry.addSupportedGenerator(configuration);
            }
            LinkedHashMap<String, DataListEntry> list =
                    cache.computeIfAbsent(entry.type().dataListKey(), key -> new LinkedHashMap<>());
            list.put(entry.name(), dataListEntry);
        }
    }

    private static void removeOwnEntries(LinkedHashMap<String, DataListEntry> list, EntryType type) {
        String prefix = type.namePrefix();
        try {
            list.keySet().removeIf(name -> name != null && name.startsWith(prefix));
        } catch (UnsupportedOperationException exception) {
            LOG.warn("Data list {} does not allow removal of injected entries", type.dataListKey());
        }
    }

    private static DataListEntry create(ExternalEntry entry) {
        String name = entry.name();
        DataListEntry base = newEntry(name);
        base.setReadableName(entry.displayName());
        if (entry.type().dataListType() != null) {
            base.setType(entry.type().dataListType());
        }
        // The selectors resolve the icon by texture key, so the custom icon has to be in the icon cache first
        String textureKey = entry.textureKey();
        ElementIcons.register(textureKey, ElementIcons.forEntry(entry));
        base.setTexture(textureKey);
        // Block and item selectors cast data list values to MCItem, every other table works with plain entries
        return entry.type().usesMCItem() ? new MCItem(base) : base;
    }

    private static DataListEntry newEntry(String name) {
        if (!constructorUnavailable) {
            try {
                if (entryConstructor == null) {
                    entryConstructor = DataListEntry.class.getDeclaredConstructor(String.class);
                    entryConstructor.setAccessible(true);
                }
                return entryConstructor.newInstance(name);
            } catch (ReflectiveOperationException | RuntimeException exception) {
                constructorUnavailable = true;
                LOG.warn("Falling back to dummy data list entries, unsupported generators may ignore them",
                        exception);
            }
        }
        return new DataListEntry.Dummy(name);
    }
}
