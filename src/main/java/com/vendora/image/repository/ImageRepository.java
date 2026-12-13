package com.vendora.image.repository;

import com.vendora.image.model.ImageKind;
import com.vendora.image.model.ImageRef;
import com.vendora.image.storage.UploadResult;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Every query is scoped by company.
@Repository
public class ImageRepository {

    public record Stored(String publicId, String type) {}

    private final JdbcClient jdbc;

    public ImageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long companyId, ImageKind kind, UploadResult file, String createdByType, Long createdBy) {
        return jdbc.sql("""
                        INSERT INTO images (company_id, kind, public_id, type, asset_folder, version, format, bytes,
                                            width, height, created_by_type, created_by)
                        VALUES (:cid, :kind, :publicId, :type, :folder, :version, :format, :bytes,
                                :width, :height, :byType, :by)
                        RETURNING id
                        """)
                .param("cid", companyId)
                .param("kind", kind.name())
                .param("publicId", file.publicId())
                .param("type", file.type())
                .param("folder", file.assetFolder())
                .param("version", file.version())
                .param("format", file.format())
                .param("bytes", file.bytes())
                .param("width", file.width())
                .param("height", file.height())
                .param("byType", createdByType)
                .param("by", createdBy)
                .query(Long.class)
                .single();
    }

    public Optional<ImageRef> find(long companyId, long id, ImageKind kind) {
        return jdbc.sql("""
                        SELECT id, public_id, version, format FROM images
                        WHERE company_id = :cid AND id = :id AND kind = :kind
                        """)
                .param("cid", companyId)
                .param("id", id)
                .param("kind", kind.name())
                .query(ImageRef.class)
                .optional();
    }

    public List<ImageRef> findAll(long companyId, Collection<Long> ids, ImageKind kind) {
        return jdbc.sql("""
                        SELECT id, public_id, version, format FROM images
                        WHERE company_id = :cid AND id IN (:ids) AND kind = :kind
                        """)
                .param("cid", companyId)
                .param("ids", ids)
                .param("kind", kind.name())
                .query(ImageRef.class)
                .list();
    }

    public Optional<Stored> delete(long companyId, long id, ImageKind kind) {
        return jdbc.sql("""
                        DELETE FROM images WHERE company_id = :cid AND id = :id AND kind = :kind
                        RETURNING public_id, type
                        """)
                .param("cid", companyId)
                .param("id", id)
                .param("kind", kind.name())
                .query(Stored.class)
                .optional();
    }

    public Optional<Stored> delete(long companyId, long id) {
        return jdbc.sql("DELETE FROM images WHERE company_id = :cid AND id = :id RETURNING public_id, type")
                .param("cid", companyId)
                .param("id", id)
                .query(Stored.class)
                .optional();
    }
}
