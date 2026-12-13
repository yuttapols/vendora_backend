package com.vendora.catalog.service;

import com.vendora.catalog.dto.ProductImageDto;
import com.vendora.catalog.entity.Product;
import com.vendora.catalog.repository.ProductRepository;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.image.model.ImageRef;
import com.vendora.image.model.ProductImageUrls;
import com.vendora.image.service.ImageService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

// Task 2.4 (design §4). Not transactional, like CompanyLogoService: ImageService uploads first, outside any
// transaction, then opens one around the attach step.
@Service
public class ProductImageService {

    private final ProductRepository products;
    private final ImageService images;
    private final MenuCache menu;
    private final RateLimitService rateLimits;

    public ProductImageService(
            ProductRepository products, ImageService images, MenuCache menu, RateLimitService rateLimits) {
        this.products = products;
        this.images = images;
        this.menu = menu;
        this.rateLimits = rateLimits;
    }

    public ProductImageDto change(long companyId, CurrentPrincipal actor, long productId, MultipartFile file) {
        rateLimits.consume(RateLimitRule.PRODUCT_IMAGE_UPLOAD, String.valueOf(companyId));
        // A product of another shop, or a deleted one, is a 404 before any byte leaves the server.
        products.findLive(productId).orElseThrow(ProductImageService::notFound);
        int[] version = new int[1];
        ImageRef ref = images.replaceProductImage(companyId, actor, file, imageId -> {
            // Loaded again: the product may have been deleted during the upload. Throwing here makes
            // ImageService delete the file it just uploaded.
            Product product = products.findLiveForUpdate(productId).orElseThrow(ProductImageService::notFound);
            Long old = product.changeImage(imageId);
            products.flush();
            version[0] = product.getVersion();
            menu.invalidateAfterCommit(companyId);
            return old;
        });
        ProductImageUrls urls = images.productUrls(companyId, ref.id());
        return new ProductImageDto(urls.imageUrl(), urls.thumbnailUrl(), version[0]);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
