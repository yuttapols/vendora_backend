package com.vendora.image.service;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.image.model.ImageKind;
import com.vendora.image.model.ImageRef;
import com.vendora.image.model.LogoUrls;
import com.vendora.image.model.ProductImageUrls;
import com.vendora.image.model.SlipContent;
import com.vendora.image.repository.ImageRepository;
import com.vendora.image.repository.OrphanImageRepository.Orphan;
import com.vendora.image.storage.ImageStorage;
import com.vendora.image.storage.ImageStorageException;
import com.vendora.image.storage.UploadResult;
import com.vendora.image.storage.UploadSpec;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

// companyId must come from the token or the resolved shop, never from the request body.
// replace* must not run inside a transaction: the upload would hold a DB connection.
@Service
public class ImageService {

    private static final Logger log = LoggerFactory.getLogger(ImageService.class);

    private final ImageValidator validator;
    private final ImageStorage storage;
    private final ImageRepository images;
    private final OrphanImageCleaner cleaner;
    private final ImageUrls urls;
    private final TransactionTemplate tx;
    private final String env;
    private final String productPreset;

    public ImageService(
            ImageValidator validator,
            ImageStorage storage,
            ImageRepository images,
            OrphanImageCleaner cleaner,
            ImageUrls urls,
            TransactionTemplate tx,
            VendoraProperties props) {
        this.validator = validator;
        this.storage = storage;
        this.images = images;
        this.cleaner = cleaner;
        this.urls = urls;
        this.tx = tx;
        this.env = props.images().env();
        this.productPreset = props.images().productPreset();
    }

    @Transactional(propagation = Propagation.NEVER)
    public ImageRef replaceLogo(long companyId, CurrentPrincipal actor, MultipartFile file, ImageAttacher attacher) {
        return replace(ImageKind.LOGO, companyId, actor, file, attacher);
    }

    @Transactional(propagation = Propagation.NEVER)
    public ImageRef replaceProductImage(
            long companyId, CurrentPrincipal actor, MultipartFile file, ImageAttacher attacher) {
        return replace(ImageKind.PRODUCT, companyId, actor, file, attacher);
    }

    // actor is null for a guest.
    @Transactional(propagation = Propagation.NEVER)
    public ImageRef replaceSlip(long companyId, CurrentPrincipal actor, MultipartFile file, ImageAttacher attacher) {
        return replace(ImageKind.SLIP, companyId, actor, file, attacher);
    }

    public SlipContent openSlip(long companyId, long imageId) {
        ImageRef slip = images.find(companyId, imageId, ImageKind.SLIP)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        try {
            byte[] bytes = storage.downloadPrivate(slip.publicId(), slip.format());
            return new SlipContent(bytes, "jpg".equals(slip.format()) ? "image/jpeg" : "image/" + slip.format());
        } catch (ImageStorageException e) {
            throw failed(e.getMessage());
        }
    }

    // Both URLs are null when the shop has no logo.
    public LogoUrls logoUrls(long companyId, Long imageId) {
        if (imageId == null) {
            return new LogoUrls(null, null);
        }
        return images.find(companyId, imageId, ImageKind.LOGO)
                .map(i ->
                        new LogoUrls(urls.logo(i.publicId(), i.version()), urls.receiptLogo(i.publicId(), i.version())))
                .orElseGet(() -> new LogoUrls(null, null));
    }

    // One query for any number of products. Ids that are not product images of this shop are left out.
    public Map<Long, ProductImageUrls> productUrls(long companyId, Collection<Long> imageIds) {
        if (imageIds.isEmpty()) {
            return Map.of();
        }
        return images.findAll(companyId, imageIds, ImageKind.PRODUCT).stream()
                .collect(Collectors.toMap(ImageRef::id, this::productUrls));
    }

    public ProductImageUrls productUrls(long companyId, Long imageId) {
        if (imageId == null) {
            return ProductImageUrls.NONE;
        }
        return images.find(companyId, imageId, ImageKind.PRODUCT)
                .map(this::productUrls)
                .orElse(ProductImageUrls.NONE);
    }

    // For a product that is being deleted: the caller has already cleared products.image_id in this transaction.
    // The file is queued in orphan_images and OrphanImageJob deletes it once the transaction has committed.
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseProductImages(long companyId, Collection<Long> imageIds) {
        for (Long id : imageIds) {
            images.delete(companyId, id, ImageKind.PRODUCT)
                    .ifPresent(o -> cleaner.register(companyId, o.publicId(), o.type()));
        }
    }

    private ProductImageUrls productUrls(ImageRef i) {
        return new ProductImageUrls(
                urls.product(i.publicId(), i.version(), 1200), urls.product(i.publicId(), i.version(), 400));
    }

    private ImageRef replace(
            ImageKind kind, long companyId, CurrentPrincipal actor, MultipartFile file, ImageAttacher attacher) {
        ValidImage valid = validator.validate(kind, file);
        String preset = kind == ImageKind.PRODUCT ? productPreset : kind.preset();
        UploadSpec spec =
                new UploadSpec(preset, ImageFolders.of(env, kind, companyId), kind.deliveryType(), kind.maxEdge());
        UploadResult uploaded = upload(valid.bytes(), spec);
        if (!spec.type().equals(uploaded.type()) || !spec.assetFolder().equals(uploaded.assetFolder())) {
            discard(companyId, uploaded);
            throw failed("expected " + spec + " but got " + uploaded);
        }
        Orphan[] replaced = new Orphan[1];
        ImageRef ref;
        try {
            ref = tx.execute(status -> {
                long id = images.insert(
                        companyId,
                        kind,
                        uploaded,
                        actor == null ? "GUEST" : actor.type().name(),
                        actor == null ? null : actor.id());
                Long old = attacher.attach(id);
                if (old != null) {
                    images.delete(companyId, old)
                            .ifPresent(o -> replaced[0] = cleaner.register(companyId, o.publicId(), o.type()));
                }
                return new ImageRef(id, uploaded.publicId(), uploaded.version(), uploaded.format());
            });
        } catch (RuntimeException e) {
            discard(companyId, uploaded);
            throw e;
        }
        if (replaced[0] != null) {
            cleaner.destroy(replaced[0]);
        }
        return ref;
    }

    private UploadResult upload(byte[] bytes, UploadSpec spec) {
        try {
            return storage.upload(bytes, spec);
        } catch (ImageStorageException e) {
            throw failed(e.getMessage());
        }
    }

    private void discard(long companyId, UploadResult uploaded) {
        cleaner.discard(companyId, uploaded.publicId(), uploaded.type());
    }

    private static BusinessException failed(String reason) {
        log.error("Image storage failed: {}", reason);
        return new BusinessException(ErrorCode.IMAGE_STORAGE_FAILED);
    }
}
