-- Images stored on Cloudinary. Rows keep ids and metadata only, never delivery URLs.
CREATE TABLE images (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id      BIGINT       NOT NULL REFERENCES companies(id),
    kind            VARCHAR(10)  NOT NULL CHECK (kind IN ('LOGO','PRODUCT','SLIP')),
    public_id       VARCHAR(255) NOT NULL UNIQUE,
    type            VARCHAR(15)  NOT NULL,
    asset_folder    VARCHAR(255) NOT NULL,
    version         BIGINT       NOT NULL,
    format          VARCHAR(10)  NOT NULL CHECK (format IN ('jpg','png','webp')),
    bytes           BIGINT       NOT NULL CHECK (bytes > 0),
    width           INT          NOT NULL CHECK (width > 0),
    height          INT          NOT NULL CHECK (height > 0),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by_type VARCHAR(10)  NOT NULL CHECK (created_by_type IN ('STAFF','CUSTOMER','GUEST')),
    created_by      BIGINT,
    CONSTRAINT uq_images_company_id UNIQUE (company_id, id),
    CONSTRAINT ck_images_type_by_kind CHECK (type = CASE kind WHEN 'SLIP' THEN 'authenticated' ELSE 'upload' END),
    CONSTRAINT ck_images_folder_company CHECK (split_part(asset_folder, '/', 4) = company_id::text)
);

-- Composite FKs: a row can only point at an image of the same shop. Deferred so replace can delete the old image
-- in the same transaction as the switch.
ALTER TABLE companies DROP COLUMN logo_path, ADD COLUMN logo_image_id BIGINT;
ALTER TABLE companies ADD CONSTRAINT fk_companies_logo_image
    FOREIGN KEY (id, logo_image_id) REFERENCES images (company_id, id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE products DROP COLUMN image_path, ADD COLUMN image_id BIGINT;
ALTER TABLE products ADD CONSTRAINT fk_products_image
    FOREIGN KEY (company_id, image_id) REFERENCES images (company_id, id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE payments DROP COLUMN slip_path, ADD COLUMN slip_image_id BIGINT;
ALTER TABLE payments ADD CONSTRAINT fk_payments_slip_image
    FOREIGN KEY (company_id, slip_image_id) REFERENCES images (company_id, id) DEFERRABLE INITIALLY DEFERRED;

-- Cloudinary files whose delete has not succeeded yet. No FK: the row must outlive the shop.
CREATE TABLE orphan_images (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id      BIGINT       NOT NULL,
    public_id       VARCHAR(255) NOT NULL UNIQUE,
    type            VARCHAR(15)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_error      VARCHAR(300),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_orphan_images_due ON orphan_images (next_attempt_at);

INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('error.IMAGE_STORAGE_FAILED', 'th', 'ERROR', 'อัปโหลดรูปไม่ได้ในขณะนี้ กรุณาลองใหม่ภายหลัง'),
    ('error.IMAGE_STORAGE_FAILED', 'en', 'ERROR', 'The image could not be uploaded right now. Please try again later.');
