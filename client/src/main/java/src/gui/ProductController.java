package src.gui;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.layout.BorderPane;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import src.api.*;
import src.client.*;
import src.csv.CsvSchema;
import src.model.CatalogItem;
import src.model.Editable;
import src.model.Product;
import src.serializable.CatalogVersions;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class ProductController {

    private static final String TITLE_LOAD = "Загрузка";
    private static final String TITLE_SAVE = "Сохранение";
    private static final String TITLE_ADD = "Добавление";
    private static final String TITLE_EDIT = "Изменение";
    private static final String TITLE_DEL = "Удаление";
    private static final String TITLE_GEN = "Генерация";
    private static final String TITLE_SEARCH = "Поиск";
    private static final String TITLE_RANGE = "Диапазон";
    private static final String TITLE_CONFIRM = "Очистка дерева";

    private final Stage stage;
    private final ProductView view = new ProductView();
    private final ApiClient api;
    private final OperationSupport ops;
    private final ScheduledExecutorService watcher = Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("catalog-changes").factory());
    private volatile String revision;
    private volatile boolean closed;
    private TreeSnapshot last;
    private boolean offline;
    private String previousStatus;
    private Path currentFile;

    public ProductController(Stage stage, ApiClient api) {
        this.stage = stage;
        this.api = api;
        this.ops = new OperationSupport(stage, view);
        ops.setOnIdle(() -> {
            refreshSelectionButtons();
            refreshExportButton();
        });
        view.table.getSelectionModel().selectedItemProperty()
                .addListener((o, a, b) -> refreshSelectionButtons());

        view.loadButton.setOnAction(e -> onLoad());
        view.saveButton.setOnAction(e -> onSave());
        view.importButton.setOnAction(e -> onImport());
        view.exportButton.setOnAction(e -> onExport());
        view.addButton.setOnAction(e -> onAdd());
        view.editButton.setOnAction(e -> onEdit());
        view.delButton.setOnAction(e -> onDelete());
        view.genButton.setOnAction(e -> onGenerate());
        view.statsButton.setOnAction(e -> showNodeStats());
        view.clearButton.setOnAction(e -> onClear());
        view.rangeButton.setOnAction(e -> onRange());
        view.showAllBtn.setOnAction(e -> refreshTable());
        view.showAllBtn.setText("Обновить / показать всё");
        view.searchField.setOnAction(e -> onSearch());

        refreshExportButton();
    }

    public BorderPane getView() { return view.root; }

    public void connect() {
        // Замена старого onChange. Полный снимок нужен только при изменении версии.
        watcher.scheduleWithFixedDelay(this::poll, 0, 1, TimeUnit.SECONDS);
    }

    public void close() {
        closed = true;
        watcher.shutdownNow();
        ops.cancel();
    }

    private void poll() {
        if (closed || ops.isBusy()) return;
        String before = revision;
        try {
            TreeSnapshot fresh = before == null || !before.equals(api.revision()) ? api.snapshot() : null;
            Platform.runLater(() -> {
                if (closed || ops.isBusy() || !java.util.Objects.equals(before, revision)) return;
                if (offline) {
                    if (view.statusLabel.getText().startsWith("Нет связи")) ops.setStatus(previousStatus);
                    offline = false;
                }
                if (fresh == null) return;
                if (last == null && fresh.products().isEmpty()) {
                    last = fresh;
                    revision = fresh.revision();
                    refreshExportButton();
                } else apply(fresh, true);
            });
        } catch (ApiException ex) {
            Platform.runLater(() -> {
                if (closed || ops.isBusy() || offline || !java.util.Objects.equals(before, revision)) return;
                previousStatus = view.statusLabel.getText();
                offline = true;
                ops.setStatus("Нет связи. " + ex.getMessage());
            });
        }
    }

    private <T> void request(String title, String progress, Callable<T> work, Consumer<T> success) {
        Task<T> task = new Task<>() {
            @Override protected T call() throws Exception { return work.call(); }
        };
        ops.run(task, progress, success, title);
    }

    // Запись никогда не повторяется автоматически при сбое следующего чтения.
    private void change(String title, Runnable operation, Runnable success) {
        request(title, title + "…", () -> {
            try {
                operation.run();
            } catch (ApiException ex) {
                if (ex.kind() == ApiException.Kind.HTTP && ex.status() < 500) throw ex;
                throw new IllegalStateException(ex.getMessage()
                        + "\nПроверьте результат через «Обновить / показать всё» перед повтором.", ex);
            }
            try {
                return api.snapshot();
            } catch (ApiException ex) {
                throw new IllegalStateException("Изменения сохранены. Не удалось обновить данные. " + ex.getMessage(), ex);
            }
        }, snapshot -> {
            apply(snapshot, true);
            success.run();
        });
    }

    private int size() { return last == null ? 0 : last.products().size(); }

    private void apply(TreeSnapshot snapshot, boolean showAll) {
        last = snapshot;
        revision = snapshot.revision();
        offline = false;
        if (showAll) view.items.setAll(snapshot.products().stream().map(ProductMapper::fromDto).toList());
        view.visualizer.setTree(new TreeMirror(snapshot.root()));
        updateStats(snapshot.stats());
        refreshExportButton();
    }

    private void refreshTable() {
        String status = offline ? "" : view.statusLabel.getText();
        request("Обновление", "Обновление…", api::snapshot, snapshot -> {
            apply(snapshot, true);
            ops.setStatus(status);
        });
    }

    private record Preview(byte[] bytes, ImportResult result) {}

    private void preview(Path path, String format, String title, Consumer<Preview> next) {
        request(title, title + "…", () -> {
            byte[] bytes = CatalogFiles.read(path);
            return new Preview(bytes, api.preview(format, bytes));
        }, next);
    }

    private void onLoad() {
        File file = InputDialogs.chooseOpenCsv(stage, currentFile);
        if (file == null) return;
        if (size() > 0 && !Dialogs.confirm(stage, TITLE_LOAD, "Текущее дерево будет очищено. Продолжить?")) return;
        Path path = file.toPath();
        preview(path, "csv", TITLE_LOAD, data -> {
            var result = data.result();
            boolean migrate = result.sourceVersion() < CatalogVersions.CURRENT;
            if (migrate && !Dialogs.confirm(stage, "Миграция CSV",
                    "Файл версии " + result.sourceVersion() + ". Мигрировать до версии "
                            + CatalogVersions.CURRENT + "?")) {
                ops.setStatus("Загрузка отменена");
                return;
            }
            change(TITLE_LOAD, () -> api.importFile("csv", data.bytes()), () -> {
                currentFile = path;
                String mig = migrate ? " (миграция v" + result.sourceVersion()
                        + " → v" + CatalogVersions.CURRENT + ")" : "";
                ops.setStatus("Загружено: " + path.getFileName() + mig
                        + " (пропущено строк: " + result.skipped() + ")");
                if (result.skipped() > 0) Dialogs.showSkipped(stage, result.warnings(), result.skipped());
            });
        });
    }

    private void onSave() {
        File file = InputDialogs.chooseSaveCsv(stage, currentFile);
        if (file == null)
            return;

        Integer version = InputDialogs.chooseVersion(stage, CsvSchema.CURRENT_VERSION, "Версия CSV");
        if (version == null)
            return;

        if (version < CsvSchema.CURRENT_VERSION) {
            String loss = CatalogVersions.lossFromTo(CsvSchema.CURRENT_VERSION, version);
            if (!Dialogs.confirm(stage, "Потеря данных",
                    "Сохранение в CSV v" + version + " приведёт к потере полей:\n"
                            + loss + "\nПродолжить?")) return;
        }
        Path path = file.toPath();
        request(TITLE_SAVE, "Сохранение…", () -> {
            CatalogFiles.save(path, api.exportFile("csv", version));
            return null;
        }, ignored -> {
            currentFile = path;
            ops.setStatus("Сохранено: " + path.getFileName() + " (v" + version + ")");
        });
    }

    private FileChooser serialChooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("JSON (*.json)", "*.json"),
                new FileChooser.ExtensionFilter("BIN (*.bin)", "*.bin")
        );
        return chooser;
    }

    private String formatFor(File file) {
        String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".json"))
            return "json";

        if (name.endsWith(".bin"))
            return "bin";

        throw new IllegalArgumentException(
                "Выберите файл .json или .bin");
    }

    private void onExport() {
        FileChooser chooser = serialChooser("Экспорт каталога");
        chooser.setInitialFileName("catalog.json");
        File file = chooser.showSaveDialog(stage);
        if (file == null)
            return;

        final String format;
        try {
            format = formatFor(file);
        } catch (IllegalArgumentException ex) {
            Dialogs.showError(stage, "Экспорт", ex.getMessage());
            return;
        }

        Integer version = InputDialogs.chooseVersion(stage, CatalogVersions.CURRENT, "Версия экспорта");
        if (version == null)
            return;

        if (version < CatalogVersions.CURRENT) {
            String loss = CatalogVersions.lossFromTo(CatalogVersions.CURRENT, version);
            if (!Dialogs.confirm(stage, "Потеря данных",
                    "Экспорт в v" + version + " приведёт к потере полей:\n" + loss + "\nПродолжить?"))
                return;
        }

        request("Экспорт", "Экспорт…", () -> {
            CatalogFiles.save(file.toPath(), api.exportFile(format, version));
            return null;
        }, ignored -> ops.setStatus("Экспортировано: " + file.getName() + " (v" + version + ")"));
    }

    private void onImport() {
        File file = serialChooser("Импорт каталога").showOpenDialog(stage);
        if (file == null)
            return;

        final String format;
        try {
            format = formatFor(file);
        } catch (IllegalArgumentException ex) {
            Dialogs.showError(stage, "Импорт", ex.getMessage());
            return;
        }

        preview(file.toPath(), format, "Импорт", data -> {
                    var result = data.result();
                    boolean migrate = result.sourceVersion() != result.targetVersion();
                    if (size() > 0 || migrate) {
                        StringBuilder msg = new StringBuilder();
                        msg.append("Файл: ").append(file.getName()).append("\n")
                                .append("Формат: ").append(format).append("\n")
                                .append("Версия в файле: v").append(result.sourceVersion()).append("\n")
                                .append("Записей: ").append(result.count()).append("\n\n");
                        if (size() > 0)
                            msg.append("Текущее дерево будет заменено.\n");
                        if (migrate)
                            msg.append("Мигрировать до версии ")
                                    .append(result.targetVersion()).append("?");
                        if (!Dialogs.confirm(stage, "Импорт", msg.toString())) {
                            ops.setStatus("Импорт отменён");
                            return;
                        }
                    }
                    change("Импорт", () -> api.importFile(format, data.bytes()), () -> {
                        String mig = migrate ? " (миграция v" + result.sourceVersion()
                                + " → v" + result.targetVersion() + ")" : "";
                        ops.setStatus("Импортировано: " + result.count() + " записей" + mig);
                    });
                });
    }

    private void onAdd() {
        ProductDialog d = new ProductDialog(stage, null, this::keyExists);
        d.showAndWait().ifPresent(p -> change(TITLE_ADD, () -> api.create(ProductMapper.toDto(p)),
                () -> ops.setStatus("Добавлено: " + p.getItemNumber())));
    }

    // Подсказка в уже открытой форме. Сервер проверяет уникальность повторно при записи.
    private boolean keyExists(int key) {
        return last != null && last.products().stream().anyMatch(p -> p.itemNumber() == key);
    }

    private void onEdit() {
        CatalogItem sel = view.table.getSelectionModel().getSelectedItem();
        if (!(sel instanceof Product existing)) return;
        ProductDialog d = new ProductDialog(stage, existing, this::keyExists);
        d.showAndWait().ifPresent(updated -> change(TITLE_EDIT,
                () -> api.update(existing.getItemNumber(), ProductMapper.toDto(updated)),
                () -> ops.setStatus("Изменено: " + updated.getItemNumber())));
    }

    private void onDelete() {
        CatalogItem sel = view.table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        change(TITLE_DEL, () -> api.delete(sel.getItemNumber()),
                () -> ops.setStatus("Удалено: " + sel.getItemNumber()));
    }

    private record SearchResult(Optional<ProductDto> product, TreeSnapshot snapshot) {}

    private void onSearch() {
        String s = view.searchField.getText().trim();
        if (s.isEmpty())
            return;

        int key;
        try { key = Integer.parseInt(s); }
        catch (NumberFormatException e) {
            Dialogs.showError(stage, TITLE_SEARCH,
                    InputDialogs.isNumericWithOptionalSign(s) ? "Артикул не помещается в int"
                            : "Артикул должен быть целым числом");
            return;
        }

        request(TITLE_SEARCH, "Поиск…", () -> new SearchResult(api.findByKey(key), api.snapshot()), result -> {
            apply(result.snapshot(), !result.snapshot().revision().equals(revision));
            CatalogItem found = result.product().map(ProductMapper::fromDto).orElse(null);
            if (found == null) {
                ops.setStatus("Не найдено: " + key);
                view.table.getSelectionModel().clearSelection();
            } else {
                ops.setStatus("Найдено: " + key);
                view.table.getSelectionModel().select(found);
                view.table.scrollTo(found);
            }
        });
    }

    private record RangeResult(List<ProductDto> products, TreeSnapshot snapshot) {}

    private void onRange() {
        String fromText = view.rangeFrom.getText();
        String toText = view.rangeTo.getText();
        Integer from = InputDialogs.parseOrNull(fromText);
        Integer to = InputDialogs.parseOrNull(toText);

        if (from == null || to == null) {
            String msg = (InputDialogs.isBlank(fromText) || InputDialogs.isBlank(toText))
                    ? "Введите оба числа"
                    : (InputDialogs.isNumericWithOptionalSign(fromText.trim())
                    && InputDialogs.isNumericWithOptionalSign(toText.trim()))
                    ? "Одно из значений не помещается в int"
                    : "Введите оба числа";
            Dialogs.showError(stage, TITLE_RANGE, msg);
            return;
        }
        request(TITLE_RANGE, "Диапазон…", () -> new RangeResult(api.range(from, to), api.snapshot()), result -> {
            apply(result.snapshot(), false);
            view.items.setAll(result.products().stream().map(ProductMapper::fromDto).toList());
            ops.setStatus("Диапазон [" + from + ".." + to + "]: " + result.products().size()
                    + " (в дереве " + size() + ")");
        });
    }

    private void onGenerate() {
        int count = InputDialogs.askGenCount(stage);
        if (count <= 0) return;
        long seed = System.nanoTime();
        Task<String> task = new Task<>() {
            @Override protected String call() throws InterruptedException {
                Generation state = api.startGeneration(count, seed);
                try {
                    while (!state.ready() && !isCancelled()) {
                        updateProgress(state.completed(), count);
                        Thread.sleep(60);
                        state = api.generation(state.id());
                    }
                    updateProgress(count, count);
                    return state.id();
                } finally {
                    if (isCancelled()) {
                        String id = state.id();
                        Thread.startVirtualThread(() -> {
                            try { api.cancelGeneration(id); } catch (ApiException ignored) {}
                        });
                    }
                }
            }
        };
        ops.run(task, "Генерация…", id -> change(TITLE_GEN, () -> api.commitGeneration(id),
                () -> ops.setStatus("Сгенерировано: " + count + " (seed=" + seed + ")")), TITLE_GEN);
    }

    private void onClear() {
        if (size() == 0) return;
        if (!Dialogs.confirm(stage, TITLE_CONFIRM, "Текущее дерево будет очищено. Продолжить?")) return;
        change(TITLE_CONFIRM, api::clear, () -> ops.setStatus("Очищено"));
    }

    private void showNodeStats() {
        String status = view.statusLabel.getText();
        request("Статистика", "Статистика…", api::stats, s -> {
            ops.setStatus(status);
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.initOwner(stage);
            alert.setTitle("Статистика B-дерева");
            alert.setHeaderText("Заполненность узлов");
            alert.setContentText(String.format(java.util.Locale.forLanguageTag("ru-RU"),
                    "Узлов: %d%nЛистьев: %d%nКлючей: %d%nВысота: %d%n" +
                            "Средняя заполненность: %.2f%nМинимум ключей: %d%nМаксимум ключей: %d",
                    s.nodes(), s.leaves(), s.totalKeys(), s.height(),
                    s.avgFill(), s.minKeys(), s.maxKeys()));
            alert.showAndWait();
        });
    }

    private void updateStats(TreeStats s) {
        ops.setStats(String.format("узлов=%d, листьев=%d, ключей=%d, высота=%d, средн.заполн.=%.2f, min=%d, max=%d",
                s.nodes(), s.leaves(), s.totalKeys(), s.height(), s.avgFill(), s.minKeys(), s.maxKeys()));
    }

    private void refreshSelectionButtons() {
        if (ops.isBusy()) return;
        CatalogItem sel = view.table.getSelectionModel().getSelectedItem();
        view.editButton.setDisable(!(sel instanceof Editable));
        view.delButton.setDisable(sel == null);
    }

    private void refreshExportButton() {
        view.exportButton.setDisable(size() == 0);
    }
}
