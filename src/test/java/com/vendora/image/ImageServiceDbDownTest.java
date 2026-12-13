package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vendora.common.config.VendoraProperties;
import com.vendora.image.repository.ImageRepository;
import com.vendora.image.repository.OrphanImageRepository;
import com.vendora.image.service.ImageLimits;
import com.vendora.image.service.ImageService;
import com.vendora.image.service.ImageUrls;
import com.vendora.image.service.ImageValidator;
import com.vendora.image.service.OrphanImageCleaner;
import com.vendora.support.FakeImageStorage;
import com.vendora.support.TestImages;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// The DB goes down between the upload and the save.
class ImageServiceDbDownTest {

    private final FakeImageStorage storage = new FakeImageStorage();
    private ImageService service;

    @BeforeEach
    void setUp() {
        storage.reset();
        ImageRepository images = mock(ImageRepository.class);
        when(images.insert(anyLong(), any(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("save failed"));
        OrphanImageRepository orphans = mock(OrphanImageRepository.class);
        when(orphans.insert(anyLong(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("orphan insert failed"));
        VendoraProperties props = mock(VendoraProperties.class);
        when(props.images())
                .thenReturn(new VendoraProperties.Images("dev", "", 1000, 1000, 1000, "shop_product_custom"));
        service = new ImageService(
                new ImageValidator(new ImageLimits(1000, 1000, 1000)),
                storage,
                images,
                new OrphanImageCleaner(orphans, storage, Clock.systemUTC()),
                new ImageUrls("testcloud"),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                props);
    }

    @Test
    void uploadedFileIsDeletedWithoutNeedingTheDb() {
        assertThatThrownBy(this::upload).hasMessage("save failed");
        assertThat(storage.destroyed).hasSize(1);
    }

    @Test
    void originalErrorIsKept_whenCleanupFailsToo() {
        storage.failDestroy = true;
        assertThatThrownBy(this::upload).hasMessage("save failed");
    }

    // design §8 Q13: the Cloudinary preset for products is configurable until the account is confirmed.
    @Test
    void productUpload_usesConfiguredPreset() {
        assertThatThrownBy(() -> service.replaceProductImage(
                        1,
                        null,
                        new MockMultipartFile("file", "x.jpg", "image/jpeg", TestImages.jpeg(200)),
                        id -> null))
                .hasMessage("save failed");
        assertThat(storage.uploads).singleElement().satisfies(spec -> {
            assertThat(spec.preset()).isEqualTo("shop_product_custom");
            assertThat(spec.maxEdge()).isEqualTo(1600);
            assertThat(spec.type()).isEqualTo("upload");
        });
    }

    private void upload() {
        service.replaceLogo(
                1, null, new MockMultipartFile("file", "x.jpg", "image/jpeg", TestImages.jpeg(200)), id -> null);
    }
}
