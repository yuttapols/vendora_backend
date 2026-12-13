package com.vendora.catalog.mapper;

import com.vendora.catalog.dto.OptionGroupDto;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.entity.Product;
import com.vendora.image.model.ProductImageUrls;
import com.vendora.image.service.ImageService;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ProductMapper {

    private final ImageService images;

    public ProductMapper(ImageService images) {
        this.images = images;
    }

    // optionGroups null leaves the field out of the response.
    public ProductDto toDto(Product p, List<OptionGroupDto> optionGroups) {
        ProductImageUrls urls = images.productUrls(p.getCompanyId(), p.getImageId());
        return new ProductDto(
                p.getId(),
                p.getCategoryId(),
                p.getName(),
                p.getNameEn(),
                p.getDescription(),
                p.getDescriptionEn(),
                p.getSku(),
                p.getPriceSatang(),
                p.getFullPriceSatang(),
                urls.imageUrl(),
                urls.thumbnailUrl(),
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
