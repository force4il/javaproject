package src.gui;

import src.api.TreeSnapshot;
import java.util.ArrayList;
import java.util.List;

/** Только координаты и связи для исходной панели Canvas. */
public final class TreeMirror {
    private final Node root;
    private final List<Node> visited = new ArrayList<>();
    private int size;

    public TreeMirror(TreeSnapshot.Node data) {
        root = new Node(data, 0);
    }

    static TreeMirror empty() {
        return new TreeMirror(new TreeSnapshot.Node(List.of(), List.of(), false));
    }

    public Node getRoot() { return root; }
    public List<Node> getLastVisited() { return visited; }
    public int size() { return size; }
    public boolean isEmpty() { return size == 0; }

    public final class Node {
        private final List<Integer> keys;
        private final Node[] children;
        private final double[] keyX;
        private final double layoutX, layoutY;
        private boolean highlighted;

        // Тот же симметричный обход для расчёта координат, что в ЛР 5.
        private Node(TreeSnapshot.Node data, int depth) {
            keys = data.keys();
            keyX = new double[keys.size()];
            children = new Node[data.children().size()];
            layoutY = depth;
            if (data.visited()) visited.add(this);
            double sum = 0;
            for (int i = 0; i < keys.size(); i++) {
                if (!isLeaf()) children[i] = new Node(data.children().get(i), depth + 1);
                keyX[i] = size++;
                sum += keyX[i];
            }
            if (!isLeaf()) children[keys.size()] = new Node(data.children().getLast(), depth + 1);
            layoutX = keys.isEmpty() ? size : sum / keys.size();
        }

        public int getNumKeys() { return keys.size(); }
        public int getKey(int i) { return keys.get(i); }
        public boolean isLeaf() { return children.length == 0; }
        public Node getChild(int i) { return children[i]; }
        public double getLayoutX() { return layoutX; }
        public double getLayoutY() { return layoutY; }
        public double getKeyX(int i) { return keyX[i]; }
        public boolean isHighlighted() { return highlighted; }
        public void setHighlighted(boolean value) { highlighted = value; }
    }
}
