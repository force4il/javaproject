package src.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.annotation.SessionScope;
import src.exceptions.api.ApiException;
import src.exceptions.api.ValidationException;
import src.exceptions.tree.TreeOperationException;
import src.model.CatalogItem;
import src.service.GeneratorService;
import src.service.TreeService;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** До подтверждения результата генерация не меняет дерево каталога. */
@RestController
@RequestMapping("/api/generation")
@SessionScope
public class GenerationController {
    private final CatalogService catalog;
    private Job job;

    public GenerationController(CatalogService catalog) {
        this.catalog = catalog;
    }

    private static final class Job {
        final String id = UUID.randomUUID().toString();
        final String revision;
        final CompletableFuture<List<CatalogItem>> data =
                new CompletableFuture<>();

        volatile int completed;

        Job(String revision) {
            this.revision = revision;
        }

        void run(List<CatalogItem> initial, int count, long seed) {
            try {
                TreeService temporary = new TreeService();

                for (CatalogItem item : initial) {
                    if (data.isCancelled()) return;
                    temporary.insertIfAbsent(item);
                }

                new GeneratorService().generate(
                        temporary,
                        count,
                        seed,
                        i -> completed = i,
                        data::isCancelled
                );

                if (!data.isCancelled()) {
                    completed = count;
                    data.complete(temporary.all());
                }

            } catch (Exception ex) {
                data.completeExceptionally(ex);
            }
        }

        Generation status() {
            return new Generation(id, completed, data.isDone());
        }
    }

    @PostMapping
    public synchronized Generation start(
            @RequestParam int count,
            @RequestParam long seed
    ) {
        if (count < 1 || count > GeneratorService.MAX_COUNT)
            throw new ValidationException(
                    "Количество должно быть от 1 до "
                            + GeneratorService.MAX_COUNT
            );

        if (job != null)
            job.data.cancel(false);

        synchronized (catalog) {
            Job current = new Job(catalog.revision());
            var items = catalog.findAll();

            job = current;

            Thread.startVirtualThread(
                    () -> current.run(items, count, seed)
            );

            return current.status();
        }
    }

    private Job current(String id) {
        if (job == null || !job.id.equals(id))
            throw new ApiException(
                    404,
                    "NO_JOB",
                    "Задание генерации не найдено"
            );

        return job;
    }

    @GetMapping("/{id}")
    public synchronized Generation status(
            @PathVariable String id
    ) {
        return current(id).status();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void cancel(
            @PathVariable String id
    ) {
        current(id).data.cancel(false);
        job = null;
    }

    @PostMapping("/{id}/commit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void commit(
            @PathVariable String id
    ) throws TreeOperationException {

        var current = current(id);

        if (!current.data.isDone())
            throw new ValidationException(
                    "Генерация ещё не закончена"
            );

        job = null;

        synchronized (catalog) {
            if (!current.revision.equals(catalog.revision()))
                throw new ApiException(
                        409,
                        "CHANGED",
                        "Каталог изменился во время генерации. Обновите данные."
                );

            try {
                catalog.replaceAll(current.data.join());

            } catch (CompletionException ex) {
                throw new ValidationException(
                        "Ошибка генерации: "
                                + ex.getCause().getMessage()
                );
            }
        }
    }
}