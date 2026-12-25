package src.api;

import src.model.*;

/** Преобразование DTO в объекты для прежних таблицы и диалогов. */
public final class ProductMapper {
    private ProductMapper() {}

    public static CatalogItem fromDto(ProductDto p) {
        int discount = p.discountPercent() == null ? 0 : p.discountPercent();
        return switch (p.type() == null ? "Product" : p.type()) {
            case "Product" -> new Product(p.itemNumber(), p.productName(), p.category(), p.price(),
                    p.remainder(), p.supplier(), p.countryOfOrigin(), discount, p.manufactureDate());
            case "Warranty" -> new ProductWithWarranty(p.itemNumber(), p.productName(), p.category(),
                    p.price(), p.remainder(), p.startOfWarranty(), p.warrantyMonths() == null ? 0 : p.warrantyMonths(),
                    p.supplier(), p.countryOfOrigin(), discount, p.manufactureDate());
            case "Discontinued" -> new DiscontinuedProduct(p.itemNumber(), p.productName(), p.category(),
                    p.price(), p.remainder());
            default -> throw new IllegalArgumentException("Неизвестный тип товара");
        };
    }

    public static ProductDto toDto(CatalogItem i) {
        Product p = i instanceof Product x ? x : null;
        ProductWithWarranty w = i instanceof ProductWithWarranty x ? x : null;
        return new ProductDto(
                i.getType().getCsvName(),
                (long) i.getItemNumber(),
                i.getProductName(),
                i.getCategory(),
                (long) i.getPrice(),
                i.getRemainder(),
                p == null ? null : p.getSupplier(),
                p == null ? null : p.getCountryOfOrigin(),
                p == null ? null : p.getDiscountPercent(),
                p == null ? null : p.getManufactureDate(),
                w == null ? null : w.getStartOfWarranty(),
                w == null ? null : w.getWarrantyMonths()
        );
    }
}
