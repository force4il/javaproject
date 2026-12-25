package src.client;

import src.client.ApiException.Kind;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import src.api.*;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class HttpApiClient implements ApiClient, AutoCloseable {
    private static final String PRODUCTS = "/api/products";
    private final String base;
    private final HttpClient http;
    private final Duration timeout;
    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);

    public HttpApiClient(String baseUrl) {
        this(baseUrl, Duration.ofSeconds(3), Duration.ofSeconds(30));
    }

    public HttpApiClient(String baseUrl, Duration connectTimeout, Duration timeout) {
        URI uri = URI.create(baseUrl.strip());
        if (uri.getHost() == null || uri.getRawQuery() != null || uri.getFragment() != null
                || uri.getRawUserInfo() != null || uri.getPort() > 65535 || uri.getPort() == 0
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())))
            throw new IllegalArgumentException("Проверьте адрес сервера, например http://127.0.0.1:8089");
        this.base = uri.toASCIIString().replaceFirst("/+$", "");
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout)
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER))
                .version(HttpClient.Version.HTTP_1_1).build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(timeout);
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler, int expected) {
        final HttpResponse<T> response;
        try {
            response = http.send(request, handler);
        } catch (HttpTimeoutException e) {
            throw new ApiException(Kind.TIMEOUT, "Истекло время ожидания ответа от " + base, e);
        } catch (ConnectException | UnknownHostException | NoRouteToHostException e) {
            throw new ApiException(Kind.CONNECTION, "Не удалось подключиться к " + base
                    + ". Проверьте адрес, порт и запуск сервера.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(Kind.INTERRUPTED, "Ожидание ответа прервано", e);
        } catch (IOException e) {
            throw new ApiException(Kind.NETWORK, "Сбой связи с " + base + ". Проверьте соединение.", e);
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            String body = response.body() instanceof byte[] bytes ? new String(bytes, UTF_8) : response.body().toString();
            throw httpError(status, body);
        }
        if (status != expected)
            throw new ApiException(Kind.RESPONSE, "Неожиданный статус HTTP " + status, null);
        return response;
    }

    private ApiException httpError(int status, String body) {
        String code = "";
        String detail = "";
        try {
            JsonNode error = json.readTree(body);
            if (error != null) {
                code = error.path("code").asText("");
                detail = error.path("detail").asText(error.path("message").asText(""));
            }
        } catch (JsonProcessingException ignored) {
            if (!body.stripLeading().startsWith("<")) detail = body.strip();
        }
        if (detail.isBlank()) detail = switch (status) {
            case 400 -> "Некорректный запрос";
            case 404 -> "Ресурс не найден. Проверьте адрес сервера";
            case 409 -> "Такой артикул уже существует";
            case 413 -> "Файл слишком большой";
            case 422 -> "Изменение товара запрещено";
            default -> status >= 500 ? "Сервер не смог обработать запрос" : "Запрос отклонён";
        };
        return new ApiException(status, code, detail.substring(0, Math.min(800, detail.length())));
    }

    private <T> T read(HttpRequest request, int expected, Class<T> type) {
        String body = send(request, HttpResponse.BodyHandlers.ofString(UTF_8), expected).body();
        try {
            T result = json.readValue(body, type);
            if (result == null) throw invalidResponse(null);
            return result;
        } catch (JsonProcessingException e) {
            throw invalidResponse(e);
        }
    }

    private ApiException invalidResponse(Throwable cause) {
        return new ApiException(Kind.RESPONSE, "Получен некорректный ответ. Проверьте адрес и версию сервера.", cause);
    }

    private <T> T get(String path, Class<T> type) {
        return read(request(path).GET().build(), 200, type);
    }

    private <T> T post(String path, Class<T> type) {
        return read(request(path).POST(noBody()).build(), 200, type);
    }

    private static void add(StringJoiner query, String name, Object value) {
        if (value != null && !value.toString().isBlank())
            query.add(name + "=" + URLEncoder.encode(value.toString(), UTF_8));
    }

    @Override public List<ProductDto> findAll(Filter f) {
        StringJoiner q = new StringJoiner("&", "?", "").setEmptyValue("");
        add(q, "name", f.name());
        add(q, "category", f.category());
        add(q, "type", f.type());
        add(q, "minPrice", f.minPrice());
        add(q, "maxPrice", f.maxPrice());
        add(q, "minStock", f.minStock());
        return products(PRODUCTS + q);
    }

    private ProductDto checked(ProductDto p) {
        if (p == null || p.itemNumber() == null || p.productName() == null || p.category() == null
                || p.price() == null || p.remainder() == null || p.type() == null
                || p.itemNumber() < 1 || p.itemNumber() > Integer.MAX_VALUE
                || ("Warranty".equals(p.type()) && (p.startOfWarranty() == null || p.warrantyMonths() == null)))
            throw invalidResponse(null);
        return p;
    }

    private List<ProductDto> products(String path) {
        ProductDto[] result = get(path, ProductDto[].class);
        for (ProductDto p : result) checked(p);
        return List.of(result);
    }

    @Override public Optional<ProductDto> findByKey(int key) {
        try {
            return Optional.of(checked(get(PRODUCTS + "/" + key, ProductDto.class)));
        } catch (ApiException ex) {
            if (ex.status() == 404 && ex.code().equals("TREE_KEY_NOT_FOUND")) return Optional.empty();
            throw ex;
        }
    }

    private ProductDto write(String method, String path, ProductDto dto, int expected) {
        try {
            HttpRequest req = request(path).header("Content-Type", "application/json")
                    .method(method, ofString(json.writeValueAsString(dto), UTF_8)).build();
            return checked(read(req, expected, ProductDto.class));
        } catch (JsonProcessingException e) {
            throw new ApiException(Kind.REQUEST, "Не удалось подготовить данные товара", e);
        }
    }

    @Override public ProductDto create(ProductDto p) { return write("POST", PRODUCTS, p, 201); }
    @Override public ProductDto update(int key, ProductDto p) { return write("PUT", PRODUCTS + "/" + key, p, 200); }

    private void remove(String path) {
        send(request(path).DELETE().build(), HttpResponse.BodyHandlers.ofString(UTF_8), 204);
    }

    @Override public void delete(int key) { remove(PRODUCTS + "/" + key); }
    @Override public void clear() { remove(PRODUCTS); }
    @Override public List<ProductDto> range(int from, int to) {
        return products(PRODUCTS + "/range?from=" + from + "&to=" + to);
    }
    @Override public TreeStats stats() { return get(PRODUCTS + "/stats", TreeStats.class); }
    private record Revision(String revision) {}

    @Override public String revision() {
        var value = get(PRODUCTS + "/revision", Revision.class).revision();
        if (value == null) throw invalidResponse(null);
        return value;
    }

    @Override public Generation startGeneration(int count, long seed) {
        return post("/api/generation?count=" + count + "&seed=" + seed, Generation.class);
    }
    @Override public Generation generation(String id) { return get("/api/generation/" + id, Generation.class); }
    @Override public void commitGeneration(String id) {
        send(request("/api/generation/" + id + "/commit").POST(noBody()).build(),
                HttpResponse.BodyHandlers.ofString(UTF_8), 204);
    }
    @Override public void cancelGeneration(String id) { remove("/api/generation/" + id); }

    @Override public TreeSnapshot snapshot() {
        var s = get(PRODUCTS + "/export", TreeSnapshot.class);
        if (s.revision() == null || s.root() == null || s.stats() == null || s.products().size() != s.stats().totalKeys())
            throw invalidResponse(null);
        for (var p : s.products()) checked(p);
        if (keyCount(s.root()) != s.products().size()) throw invalidResponse(null);
        return s;
    }

    // Отклоняем неполный снимок до замены уже отображаемых данных.
    private int keyCount(TreeSnapshot.Node node) {
        if (!node.children().isEmpty() && node.children().size() != node.keys().size() + 1)
            throw invalidResponse(null);
        int count = node.keys().size();
        for (var child : node.children()) count += keyCount(child);
        return count;
    }

    private String extension(String format) {
        String ext = format.toLowerCase(Locale.ROOT);
        if (!Set.of("csv", "json", "bin").contains(ext))
            throw new ApiException(Kind.REQUEST, "Выберите файл CSV, JSON или BIN", null);
        return ext;
    }

    @Override public byte[] exportFile(String format, int version) {
        String path = "/api/export?format=" + extension(format) + "&version=" + version;
        var response = send(request(path).GET().build(), HttpResponse.BodyHandlers.ofByteArray(), 200);
        if (response.body().length == 0 || !response.headers().firstValue("Content-Type")
                .orElse("").startsWith("application/octet-stream"))
            throw invalidResponse(null);
        return response.body();
    }

    @Override public ImportResult preview(String format, byte[] data) {
        return upload(format, data, true);
    }

    @Override public ImportResult importFile(String format, byte[] data) {
        return upload(format, data, false);
    }

    private HttpRequest multipart(String path, String format, byte[] data) {
        String ext = extension(format);
        String boundary = "Lab6-" + UUID.randomUUID();
        String header = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"catalog."
                + ext + "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        var body = concat(ofString(header), ofByteArray(data), ofString("\r\n--" + boundary + "--\r\n"));
        return request(path).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(body).build();
    }

    private ImportResult upload(String format, byte[] data, boolean preview) {
        var req = multipart("/api/import?format=" + extension(format) + "&preview=" + preview, format, data);
        ImportResult result = read(req, 200, ImportResult.class);
        if (result.warnings() == null || result.sourceVersion() < 1 || result.targetVersion() < 1)
            throw invalidResponse(null);
        return result;
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
