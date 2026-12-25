package src.api;

public record TreeStats(int nodes, int leaves, int totalKeys, int height,
                        double avgFill, int minKeys, int maxKeys) {}
