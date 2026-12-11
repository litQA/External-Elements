package net.litqa.externalelements;

import net.mcreator.generator.GeneratorConfiguration;
import net.mcreator.generator.GeneratorFlavor;
import net.mcreator.generator.mapping.MappingLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Extends the mapping tables of every generator with the external elements.
 * <p>
 * The mapping loader of a generator configuration exposes its live tables, so an entry added here is resolved by
 * {@code NameMapper} exactly like a vanilla entry: the java form is served to code generators, the resource form
 * to resource generators. Generators whose mapping table does not mention the data list are skipped.
 */
public final class MappingInjector {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private MappingInjector() {
    }

    /**
     * Extends the mapping tables and reports, per element kind, which generators actually know the data list.
     * Generators outside these sets must not advertise the entries as supported, otherwise a workspace could pick
     * an element that its generator cannot map.
     */
    public static Map<EntryType, Set<GeneratorConfiguration>> sync(Collection<GeneratorConfiguration> configurations,
                                                                  List<ExternalEntry> entries) {
        Map<EntryType, Set<GeneratorConfiguration>> supported = new EnumMap<>(EntryType.class);
        for (EntryType type : EntryType.values()) {
            supported.put(type, new LinkedHashSet<>());
        }
        for (GeneratorConfiguration configuration : configurations) {
            MappingLoader mappings = configuration.getMappingLoader();
            if (mappings == null) {
                continue;
            }
            String generatorName = configuration.getGeneratorName();
            String loader = loaderOf(configuration);
            String minecraftVersion = configuration.getGeneratorMinecraftVersion();
            int[] version = JavaForms.parseVersion(minecraftVersion);
            boolean forgeFamily = isForgeFamily(configuration);
            for (EntryType type : EntryType.values()) {
                Map<String, Object> map = mappingTable(mappings, type.dataListKey());
                if (map == null) {
                    continue;
                }
                String javaTemplate = javaTemplate(map);
                List<ExternalEntry> group = filter(entries, type);
                int injected = inject(map, type, group, generatorName, loader, minecraftVersion,
                        javaTemplate, version, forgeFamily);
                if (injected > 0 || (group.isEmpty() && isExpressible(type, javaTemplate, version, forgeFamily))) {
                    supported.get(type).add(configuration);
                }
            }
        }
        return supported;
    }

    /**
     * Whether this plugin can express the kind as java code for the given generator.
     */
    private static boolean isExpressible(EntryType type, String javaTemplate, int[] version, boolean forgeFamily) {
        if (usableTemplate(javaTemplate)) {
            return true;
        }
        return switch (type) {
            case BLOCK, ITEM -> version != null;
            case ENCHANTMENT -> JavaForms.enchantment("minecraft:luck_of_the_sea", version, forgeFamily) != null;
            case BIOME -> false;
        };
    }

    /**
     * Whether the loader of the generator keeps its registries in {@code ForgeRegistries}.
     */
    private static boolean isForgeFamily(GeneratorConfiguration configuration) {
        try {
            GeneratorFlavor flavor = configuration.getGeneratorFlavor();
            return flavor == GeneratorFlavor.FORGE
                    || flavor == GeneratorFlavor.NEOFORGE;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static String loaderOf(GeneratorConfiguration configuration) {
        try {
            return configuration.getGeneratorFlavor() == null
                    ? null : configuration.getGeneratorFlavor().name().toLowerCase(Locale.ROOT);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * Extends one mapping table with the entries of a kind and returns how many of them were mapped.
     */
    private static int inject(Map<String, Object> map, EntryType type, List<ExternalEntry> entries,
                              String generatorName, String loader, String minecraftVersion, String javaTemplate,
                              int[] version, boolean forgeFamily) {
        String prefix = type.namePrefix();
        map.keySet().removeIf(key -> key != null && key.startsWith(prefix));
        int injected = 0;
        for (ExternalEntry entry : entries) {
            try {
                String registryName = entry.resolvedRegistryName(generatorName, loader, minecraftVersion);
                if (!ExternalEntry.isValidRegistryName(registryName)) {
                    LOG.warn("Skipping {} for {}: unresolvable registry name", entry.name(), generatorName);
                    continue;
                }
                String javaForm = javaForm(type, entry.resolvedJavaCode(generatorName, loader, minecraftVersion),
                        registryName, javaTemplate, version, forgeFamily);
                if (javaForm == null) {
                    LOG.warn("Skipping {} for {}: no java expression for Minecraft {}", entry.name(),
                            generatorName, JavaForms.describe(version));
                    continue;
                }
                map.put(entry.name(), mappingValue(map, javaForm, registryName));
                injected++;
            } catch (RuntimeException exception) {
                LOG.error("Failed to map external {} {}", type.key(), entry.name(), exception);
            }
        }
        return injected;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mappingTable(MappingLoader mappings, String dataListKey) {
        try {
            Object raw = mappings.getMapping(dataListKey);
            if (raw instanceof Map<?, ?> map) {
                return (Map<String, Object>) map;
            }
        } catch (RuntimeException exception) {
            LOG.warn("Mapping table {} is unavailable for this generator", dataListKey, exception);
        }
        return null;
    }

    /**
     * Java form template declared by the mapping table, or {@code null} when the table has none.
     */
    private static String javaTemplate(Map<String, Object> map) {
        Object template = map.get("_mcreator_map_template");
        if (template instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof String first) {
            return first;
        }
        return template instanceof String string ? string : null;
    }

    private static Object mappingValue(Map<String, Object> map, String javaForm, String registryName) {
        Object defaults = map.get("_default");
        if (defaults instanceof List<?>) {
            return List.of(javaForm, registryName);
        }
        return registryName;
    }

    /**
     * Java expression that references the element. A hand written expression wins; tables that declare a code
     * template only need the placeholders filled; block, item and enchantment expressions are derived from the
     * Minecraft version of the generator.
     */
    private static String javaForm(EntryType type, String override, String registryName, String javaTemplate,
                                   int[] version, boolean forgeFamily) {
        if (override != null) {
            return override;
        }
        if (usableTemplate(javaTemplate)) {
            String path = ExternalEntry.pathOf(registryName);
            return javaTemplate.replace("@modid", ExternalEntry.namespaceOf(registryName))
                    .replace("@registryname", path)
                    .replace("@REGISTRYNAME", path.toUpperCase(Locale.ROOT));
        }
        return switch (type) {
            case BLOCK -> JavaForms.block(registryName, version, forgeFamily);
            case ITEM -> JavaForms.item(registryName, version, forgeFamily);
            case ENCHANTMENT -> JavaForms.enchantment(registryName, version, forgeFamily);
            case BIOME -> null;
        };
    }

    /**
     * Whether a mapping template describes java code rather than a plain resource location.
     */
    private static boolean usableTemplate(String javaTemplate) {
        return javaTemplate != null && javaTemplate.indexOf('(') >= 0
                && javaTemplate.contains("@registryname") && !javaTemplate.contains("@JavaModName");
    }

    private static List<ExternalEntry> filter(List<ExternalEntry> entries, EntryType type) {
        List<ExternalEntry> result = new ArrayList<>();
        for (ExternalEntry entry : entries) {
            if (entry.type() == type) {
                result.add(entry);
            }
        }
        return result;
    }

}
