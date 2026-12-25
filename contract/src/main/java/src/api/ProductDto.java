package src.api;

import java.time.LocalDate;

public record ProductDto(
        String type,
        Long itemNumber,
        String productName,
        String category,
        Long price,
        Integer remainder,
        String supplier,
        String countryOfOrigin,
        Integer discountPercent,
        LocalDate manufactureDate,
        LocalDate startOfWarranty,
        Integer warrantyMonths
) {}
