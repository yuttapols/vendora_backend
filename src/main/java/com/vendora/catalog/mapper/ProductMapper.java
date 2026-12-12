package com.vendora.catalog.mapper;

import com.vendora.catalog.dto.OptionGroupDto;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.entity.Product;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ProductMapper {

    // optionGroups null leaves the field out of the response.
    public ProductDto toDto(Product p, List<OptionGroupDto> optionGroups) {
        return new ProductDto(
                p.getId(),
                p.getCategoryId(),
                p.getName(),
                p.getNameEn(),
                p.getDescription(),
                p.getDescriptionEn(),
                p.getSku(),
                p.getPriceSatang(),
                null,
                null,
                p.isAvailable(),
                p.isTrackStock(),
                p.getStockQty(),
                p.getLowStockThreshold(),
                ProductDto.lowStock(p.isTrackStock(), p.getStockQty(), p.getLowStockThreshold()),
                ProductDto.soldOut(p.isTrackStock(), p.getStockQty()),
                p.getSortOrder(),
                p.getVersion(),
                p.getUpdatedAt(),
                optionGroups);
    }
}
