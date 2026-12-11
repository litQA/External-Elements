package net.litqa.externalelements;

import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pushes the current library state into the mapping tables and data lists of all loaded generators.
 */
public final class Injection {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private Injection() {
    }

    /**
     * Re-applies the library. Safe to call at any time after the generators have been loaded.
     */
    public static void refresh() {
        List<ExternalEntry> entries = Library.get().all();
        Collection<GeneratorConfiguration> configurations = Generator.GENERATOR_CACHE.values();
        LOG.info("Applying {} external element(s) to {} generator(s)", entries.size(), configurations.size());

        Map<EntryType, Set<GeneratorConfiguration>> supported = new EnumMap<>(EntryType.class);
        for (EntryType type : EntryType.values()) {
            supported.put(type, Set.of());
        }
        try {
            supported = MappingInjector.sync(configurations, entries);
        } catch (RuntimeException exception) {
            LOG.error("Failed to inject external elements into the mapping tables", exception);
        }
        try {
            DataListInjector.sync(supported, entries);
        } catch (RuntimeException exception) {
            LOG.error("Failed to inject external elements into the data lists", exception);
        }
    }
}
