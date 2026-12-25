package src.api;

import src.tree.BTree;
import java.util.*;

/** В снимок попадают только ключи, порядок потомков и путь подсветки. */
final class Snapshots {
    private Snapshots() {}

    static TreeStats stats(BTree<?> tree) {
        var s = tree.stats();
        return new TreeStats(s.nodes(), s.leaves(), s.totalKeys(), s.height(), s.avgFill(), s.minKeys(), s.maxKeys());
    }

    static TreeSnapshot.Node root(BTree<?> tree) {
        return copy(tree.getRoot(), new HashSet<>(tree.getLastVisited()));
    }

    private static TreeSnapshot.Node copy(BTree.Node n, Set<BTree.Node> path) {
        List<Integer> keys = new ArrayList<>(n.getNumKeys());
        List<TreeSnapshot.Node> children = new ArrayList<>();
        for (int i = 0; i < n.getNumKeys(); i++) keys.add(n.getKey(i));
        if (!n.isLeaf()) {
            for (int i = 0; i <= n.getNumKeys(); i++) children.add(copy(n.getChild(i), path));
        }
        return new TreeSnapshot.Node(keys, children, path.contains(n));
    }
}
