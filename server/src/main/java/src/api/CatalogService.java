package src.api;

import org.springframework.stereotype.Service;
import src.exceptions.ErrorCode;
import src.exceptions.api.ReadOnlyException;
import src.exceptions.api.ValidationException;
import src.exceptions.tree.TreeOperationException;
import src.model.CatalogItem;
import src.model.Editable;
import src.service.TreeService;
import src.tree.BTree;

import java.util.List;
import java.util.UUID;

@Service
public class CatalogService {

    private final TreeService treeService;
    private String revision = UUID.randomUUID().toString();

    public CatalogService(TreeService treeService) {
        this.treeService = treeService;
    }

    private void changed() {
        revision = UUID.randomUUID().toString();
    }

    public synchronized String revision() {
        return revision;
    }

    public synchronized TreeSnapshot snapshot() {
        var t = treeService.raw();
        return new TreeSnapshot(treeService.all().stream().map(ProductMapper::toDto).toList(), Snapshots.root(t), Snapshots.stats(t), revision);
    }

    public static CatalogItem forWrite(ProductDto dto) {
        if (dto.itemNumber() == null || dto.price() == null || dto.remainder() == null)
            throw new ValidationException("Обязательные числовые поля отсутствуют");
        if ("Discontinued".equals(dto.type()))
            throw new ReadOnlyException("Нельзя создавать read-only товар через API");
        return ProductMapper.fromDto(dto);
    }

    private void validate(CatalogItem item) {
        if (!(item instanceof Editable editable))
            throw new ReadOnlyException("Товар не редактируется");

        var errors = editable.validate();
        if (!errors.isEmpty())
            throw new ValidationException(String.join("; ", errors));
    }

    public synchronized List<CatalogItem> findAll() {
        return treeService.all();
    }

    public synchronized int size() {
        return treeService.size();
    }

    public synchronized boolean isEmpty() {
        return treeService.isEmpty();
    }

    public synchronized void clear() {
        treeService.clear();
        changed();
    }

    public synchronized BTree.FillStats stats() {
        return treeService.stats();
    }

    public synchronized boolean createIfAbsent(CatalogItem item) throws TreeOperationException {
        validate(item);
        boolean ok = treeService.insertIfAbsent(item);
        if (ok)
            changed();

        return ok;
    }

    public synchronized boolean deleteIfExists(int id) throws TreeOperationException {
        boolean ok = treeService.deleteIfExists(id);
        if (ok)
            changed();

        return ok;
    }

    public synchronized void replaceAll(List<CatalogItem> items) throws TreeOperationException {
        treeService.replaceAll(items);
        changed();
    }

    public synchronized CatalogItem replace(int oldId, CatalogItem updated) throws TreeOperationException {
        if (!(findById(oldId) instanceof Editable))
            throw new ReadOnlyException("Товар не редактируется");

        validate(updated);
        treeService.replace(oldId, updated);

        changed();
        return updated;
    }

    public synchronized CatalogItem findById(int id) throws TreeOperationException {
        CatalogItem item = treeService.search(id);
        if (item == null)
            throw new TreeOperationException(ErrorCode.TREE_KEY_NOT_FOUND, "id=" + id);

        return item;
    }

    public synchronized CatalogItem create(CatalogItem item) throws TreeOperationException {
        if (!createIfAbsent(item))
            throw new TreeOperationException(ErrorCode.TREE_DUPLICATE_KEY,
                    "id=" + item.getItemNumber() + " уже существует"
            );

        return item;
    }

    public synchronized void delete(int id) throws TreeOperationException {
        if (!deleteIfExists(id))
            throw new TreeOperationException(ErrorCode.TREE_KEY_NOT_FOUND, "id=" + id);
    }

    public synchronized List<CatalogItem> range(int from, int to) throws TreeOperationException {
        return treeService.range(from, to);
    }
}