package src.api;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import src.csv.CsvLoader;
import src.csv.CsvSave;
import src.exceptions.ErrorCode;
import src.exceptions.api.*;
import src.exceptions.csv.CsvException;
import src.exceptions.csv.CsvParseException;
import src.exceptions.tree.TreeOperationException;
import src.model.CatalogItem;
import src.serializable.*;
import src.service.TreeService;

import java.nio.file.*;
import java.io.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class TransferController {
    private final CatalogService service;

    public TransferController(CatalogService service) { this.service = service; }

    private Serializer<List<CatalogItem>> serializer(String format) {
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "json" -> new JsonCatalogSerializer();
            case "bin" -> new BinaryCatalogSerializer();
            default -> throw new UnsupportedFormatException("Формат должен быть json, bin или csv");
        };
    }

    @RequestMapping(value = "/export", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<byte[]> export(@RequestParam String format, @RequestParam(defaultValue = "3") int version)
            throws IOException, CsvException {
        String ext = format.toLowerCase(Locale.ROOT);
        Path tmp = Files.createTempFile("catalog-", ".tmp");
        try {
            var data = service.findAll();
            if (ext.equals("csv")) CsvSave.save(data, tmp, version);
            else serializer(ext).save(data, tmp, version);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=catalog." + ext)
                    .contentType(MediaType.APPLICATION_OCTET_STREAM).body(Files.readAllBytes(tmp));
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static Path receive(MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 256L * 1024 * 1024)
            throw new FileSizeException("Недопустимый размер файла");
        Path tmp = Files.createTempFile("catalog-", ".tmp");
        try {
            file.transferTo(tmp);
            return tmp;
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    static CsvLoader.LoadResult loadCsv(Path file) throws CsvException {
        var result = new CsvLoader().load(file);
        var temporary = new TreeService();
        var accepted = new ArrayList<CatalogItem>();
        var skipped = new ArrayList<>(result.skippedRows());
        for (var item : result.items()) {
            try {
                if (temporary.insertIfAbsent(item)) accepted.add(item);
                else skipped.add(new CsvLoader.SkippedRow(-1, new CsvParseException(
                        ErrorCode.TREE_DUPLICATE_KEY, "Повторный артикул: " + item.getItemNumber())));
            } catch (TreeOperationException ex) {
                skipped.add(new CsvLoader.SkippedRow(-1,
                        new CsvParseException(ErrorCode.PARSE_ERROR, ex.getMessage(), ex)));
            }
        }
        return new CsvLoader.LoadResult(accepted, skipped, result.sourceVersion());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult load(@RequestParam String format, @RequestParam MultipartFile file,
                             @RequestParam(defaultValue = "false") boolean preview)
            throws IOException, TreeOperationException, CsvException {
        Path tmp = receive(file);
        List<CatalogItem> items;
        int source;
        int skipped = 0;
        List<ImportResult.SkippedRow> warnings = List.of();
        try {
            if ("csv".equalsIgnoreCase(format)) {
                var result = loadCsv(tmp);
                items = result.items();
                source = result.sourceVersion();
                skipped = result.skippedRows().size();
                warnings = result.skippedRows().stream().limit(50)
                        .map(r -> new ImportResult.SkippedRow(r.lineNumber(), r.cause().getMessage())).toList();
            } else {
                var result = serializer(format).load(tmp);
                items = result.data();
                source = result.sourceVersion();
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        if (!preview) service.replaceAll(items);
        return new ImportResult(items.size(), source, CatalogVersions.CURRENT, skipped, warnings);
    }
}
