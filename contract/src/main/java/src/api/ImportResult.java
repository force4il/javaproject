package src.api;

import java.util.List;

public record ImportResult(int count, int sourceVersion, int targetVersion,
                           int skipped, List<SkippedRow> warnings) {
    public record SkippedRow(long lineNumber, String message) {}
}
