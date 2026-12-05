package cn.xd1137.viaproxy.commandapi.brigadier;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Appends plugin command graphs to a backend graph without replacing backend nodes.
 * Node indices and redirect targets in each appended graph are shifted by its offset.
 */
public final class BrigadierTreeMerger {
    private BrigadierTreeMerger() {
    }

    public static BrigadierCommandTree merge(BrigadierCommandTree backend,
                                             List<BrigadierCommandTree> pluginTrees) {
        Objects.requireNonNull(backend, "backend");
        Objects.requireNonNull(pluginTrees, "pluginTrees");

        List<BrigadierNode> merged = new ArrayList<>(backend.nodes());
        List<Integer> rootChildren = new ArrayList<>(backend.root().children());
        Set<String> rootNames = new HashSet<>();
        for (int child : rootChildren) rootNames.add(merged.get(child).name());

        for (BrigadierCommandTree pluginTree : pluginTrees) {
            Objects.requireNonNull(pluginTree, "plugin tree");
            int offset = merged.size();
            for (int child : pluginTree.root().children()) {
                String name = pluginTree.nodes().get(child).name();
                if (!rootNames.add(name)) {
                    throw new IllegalArgumentException("Command root conflicts with an existing command: " + name);
                }
                rootChildren.add(child + offset);
            }
            for (int i = 1; i < pluginTree.nodes().size(); i++) {
                merged.add(pluginTree.nodes().get(i).remap(offset));
            }
        }

        merged.set(0, backend.root().withChildren(rootChildren));
        return new BrigadierCommandTree(merged);
    }
}
