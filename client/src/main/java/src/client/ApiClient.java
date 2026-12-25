package src.client;

import src.api.*;

import java.util.List;
import java.util.Optional;

/** Сетевой контракт GUI. Все вызовы выполняются вне потока JavaFX. */
public interface ApiClient {
    record Filter(String name, String category, String type, Integer minPrice, Integer maxPrice, Integer minStock) {}

    default List<ProductDto> findAll() { return findAll(new Filter(null, null, null, null, null, null)); }
    List<ProductDto> findAll(Filter filter);
    Optional<ProductDto> findByKey(int key);
    ProductDto create(ProductDto product);
    ProductDto update(int oldKey, ProductDto product);
    void delete(int key);
    List<ProductDto> range(int from, int to);
    TreeStats stats();
    TreeSnapshot snapshot();
    String revision();
    Generation startGeneration(int count, long seed);
    Generation generation(String id);
    void commitGeneration(String id);
    void cancelGeneration(String id);
    void clear();
    byte[] exportFile(String format, int version);
    ImportResult preview(String format, byte[] bytes);
    ImportResult importFile(String format, byte[] bytes);
}
