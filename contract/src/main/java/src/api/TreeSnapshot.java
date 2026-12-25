package src.api;

import java.util.List;

/** Товары и структура зафиксированы за одно чтение под блокировкой сервера. */
public record TreeSnapshot(List<ProductDto> products, Node root, TreeStats stats, String revision) {
    public TreeSnapshot {
        products = List.copyOf(products);
    }

    public record Node(List<Integer> keys, List<Node> children, boolean visited) {
        public Node {
            keys = List.copyOf(keys);
            children = List.copyOf(children);
        }
    }
}
