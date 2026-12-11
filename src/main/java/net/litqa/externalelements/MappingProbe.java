package net.litqa.externalelements;

import net.mcreator.generator.mapping.NameMapper;
import net.mcreator.minecraft.DataListLoader;
import net.mcreator.workspace.Workspace;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;

/**
 * Temporary diagnostics: reports what MCreator itself resolves for the injected block and item entries.
 * <p>
 * Procedure code generation asks the mapping table for two things: the Java expression (column 0) and the
 * registry name (column 1). Logging both, plus the raw table value, tells us exactly where a generated
 * reference goes wrong without guessing from the generated sources.
 */
final class MappingProbe {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private MappingProbe() {
    }

    static void run(Workspace workspace) {
        if (workspace == null || workspace.getGenerator() == null) {
            return;
        }
        try {
            for (ExternalEntry entry : Library.get().all()) {
                if (entry.type() != EntryType.BLOCK && entry.type() != EntryType.ITEM) {
                    continue;
                }
                String table = entry.type().dataListKey();
                Map<?, ?> mappings = workspace.getGenerator().getMappings().getMapping(table);
                NameMapper mapper = new NameMapper(workspace, table);
                boolean inDataList = DataListLoader.loadDataList(table).stream()
                        .anyMatch(current -> current.getName().equals(entry.name()));
                LOG.info("Probe {} | column0={} | column1={} | inDataList={} | raw={}", entry.name(),
                        mapper.getMapping(entry.name(), 0), mapper.getMapping(entry.name(), 1), inDataList,
                        mappings == null ? "no-mapping-table" : mappings.get(entry.name()));
            }
        } catch (RuntimeException exception) {
            LOG.warn("Mapping probe failed", exception);
        }
    }
}
