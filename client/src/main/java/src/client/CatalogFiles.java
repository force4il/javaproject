package src.client;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.CancellationException;

/** На стороне клиента остаются выбор пути, чтение и запись байтов. */
public final class CatalogFiles {
    private CatalogFiles() {}

    public static byte[] read(Path path) throws IOException {
        if (Files.size(path) > 256L * 1024 * 1024) throw new IOException("Недопустимый размер файла");
        return Files.readAllBytes(path);
    }

    public static void save(Path path, byte[] bytes) throws IOException {
        Path target = path.toAbsolutePath();
        Path tmp = Files.createTempFile(target.getParent(), ".catalog-", ".tmp");
        try {
            Files.write(tmp, bytes);
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
