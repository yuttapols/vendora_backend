-- V1: initial schema, copied from vendora_document/docs/06-database-design.md §3
CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- =========================================================
-- Company / Shop
-- =========================================================
CREATE TABLE companies (
    id                              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    slug                            CITEXT       NOT NULL UNIQUE
                                    CHECK (slug::text ~ '^[a-z0-9](?:[a-z0-9-]{1,38}[a-z0-9])$'),
    slug_changed_at                 TIMESTAMPTZ,
    name                            VARCHAR(120) NOT NULL,
    name_en                         VARCHAR(120),
    shop_type                       VARCHAR(20)  NOT NULL CHECK (shop_type IN ('RETAIL_QUEUE','DINE_IN_TABLE')),
    status                          VARCHAR(30)  NOT NULL DEFAULT 'PENDING_VERIFICATION'
                                    CHECK (status IN ('PENDING_VERIFICATION','ACTIVE','SUSPENDED')),
    suspended_reason                VARCHAR(300),
    -- subscription (เตรียมไว้ — MVP ไม่มี logic อ่าน)
    plan                            VARCHAR(30)  NOT NULL DEFAULT 'FREE',
    trial_ends_at                   TIMESTAMPTZ,
    -- publish / open state
    is_published                    BOOLEAN      NOT NULL DEFAULT FALSE,
    is_temporarily_closed           BOOLEAN      NOT NULL DEFAULT FALSE,
    onboarding_completed_at         TIMESTAMPTZ,
    -- profile
    logo_path                       VARCHAR(255),
    phone                           VARCHAR(20),
    address                         VARCHAR(500),
    tax_id                          VARCHAR(13),
    timezone                        VARCHAR(40)  NOT NULL DEFAULT 'Asia/Bangkok',
    default_locale                  VARCHAR(5)   NOT NULL DEFAULT 'th' CHECK (default_locale IN ('th','en')),
    -- theme
    theme_preset                    VARCHAR(20)  NOT NULL DEFAULT 'vendora'
                                    CHECK (theme_preset IN ('vendora','sunset','ocean','berry','forest','plum','charcoal')),
    theme_primary_hex               CHAR(7)      CHECK (theme_primary_hex ~ '^#[0-9A-Fa-f]{6}$'),
    -- ordering settings
    queue_prefix                    VARCHAR(3)   NOT NULL DEFAULT 'A' CHECK (queue_prefix ~ '^[A-Z]{1,3}$'),
    table_order_requires_open_bill  BOOLEAN      NOT NULL DEFAULT FALSE,
    notify_new_order_email          BOOLEAN      NOT NULL DEFAULT FALSE,
    employee_can_adjust_stock       BOOLEAN      NOT NULL DEFAULT FALSE,
    employee_can_view_reports       BOOLEAN      NOT NULL DEFAULT FALSE,
    -- receipt
    receipt_paper_width             SMALLINT     NOT NULL DEFAULT 80 CHECK (receipt_paper_width IN (58, 80)),
    receipt_footer                  VARCHAR(300),
    kitchen_ticket_show_price       BOOLEAN      NOT NULL DEFAULT FALSE,
    -- points
    points_enabled                  BOOLEAN      NOT NULL DEFAULT FALSE,
    points_earn_satang_per_point    INT          NOT NULL DEFAULT 2500 CHECK (points_earn_satang_per_point > 0),
    points_redeem_satang_per_point  INT          NOT NULL DEFAULT 100  CHECK (points_redeem_satang_per_point > 0),
    created_at                      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version                         INT          NOT NULL DEFAULT 0
);
CREATE INDEX idx_companies_status ON companies (status);
CREATE INDEX idx_companies_name_trgm ON companies USING gin (name gin_trgm_ops);

CREATE TABLE company_payment_settings (
    company_id              BIGINT PRIMARY KEY REFERENCES companies(id),
    cash_enabled            BOOLEAN      NOT NULL DEFAULT TRUE,
    promptpay_enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    promptpay_id            VARCHAR(13)  CHECK (promptpay_id ~ '^(0[0-9]{9}|[0-9]{13})$'),
    promptpay_account_name  VARCHAR(120),
    bank_transfer_enabled   BOOLEAN      NOT NULL DEFAULT FALSE,
    bank_code               VARCHAR(10),
    bank_name               VARCHAR(100),
    bank_account_name       VARCHAR(120),
    bank_account_no         VARCHAR(20)  CHECK (bank_account_no ~ '^[0-9]{10,15}$'),
    slip_upload_enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (NOT promptpay_enabled OR promptpay_id IS NOT NULL),
    CHECK (NOT bank_transfer_enabled OR (bank_name IS NOT NULL AND bank_account_name IS NOT NULL AND bank_account_no IS NOT NULL))
);

CREATE TABLE business_hours (
    company_id   BIGINT   NOT NULL REFERENCES companies(id),
    day_of_week  SMALLINT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),  -- ISO: 1=Mon … 7=Sun
    is_closed    BOOLEAN  NOT NULL DEFAULT FALSE,
    open_time    TIME,
    close_time   TIME,                                                    -- close < open = ข้ามเที่ยงคืน
    PRIMARY KEY (company_id, day_of_week),
    CHECK (is_closed OR (open_time IS NOT NULL AND close_time IS NOT NULL))
);

-- =========================================================
-- Identity
-- =========================================================
CREATE TABLE users (                     -- staff + SUPER_ADMIN
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id         BIGINT       REFERENCES companies(id),
    email              CITEXT       NOT NULL UNIQUE,
    password_hash      VARCHAR(100),                    -- NULL ระหว่าง INVITED
    full_name          VARCHAR(120) NOT NULL,
    role               VARCHAR(20)  NOT NULL CHECK (role IN ('SUPER_ADMIN','ADMIN_COMPANY','EMPLOYEE')),
    status             VARCHAR(20)  NOT NULL DEFAULT 'INVITED' CHECK (status IN ('INVITED','ACTIVE','DISABLED')),
    locale             VARCHAR(5)   NOT NULL DEFAULT 'th' CHECK (locale IN ('th','en')),
    email_verified_at  TIMESTAMPTZ,
    token_version      INT          NOT NULL DEFAULT 0,
    last_login_at      TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version            INT          NOT NULL DEFAULT 0,
    CHECK ((role = 'SUPER_ADMIN') = (company_id IS NULL))
);
CREATE INDEX idx_users_company ON users (company_id, role, status);

CREATE TABLE customers (                 -- สมาชิก ผูกกับร้านเดียว
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id        BIGINT       NOT NULL REFERENCES companies(id),
    phone             VARCHAR(10)  CHECK (phone ~ '^0[0-9]{8,9}$'),
    email             CITEXT,
    password_hash     VARCHAR(100) NOT NULL,
    display_name      VARCHAR(60)  NOT NULL,
    locale            VARCHAR(5)   NOT NULL DEFAULT 'th',
    points_balance    INT          NOT NULL DEFAULT 0 CHECK (points_balance >= 0),
    status            VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED')),
    token_version     INT          NOT NULL DEFAULT 0,
    last_login_at     TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version           INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    UNIQUE (company_id, phone),
    UNIQUE (company_id, email),
    CHECK (phone IS NOT NULL OR email IS NOT NULL)
);

CREATE TABLE refresh_tokens (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    principal_type   VARCHAR(10)  NOT NULL CHECK (principal_type IN ('STAFF','CUSTOMER')),
    principal_id     BIGINT       NOT NULL,
    family_id        UUID         NOT NULL,
    token_hash       CHAR(64)     NOT NULL UNIQUE,
    expires_at       TIMESTAMPTZ  NOT NULL,
    revoked_at       TIMESTAMPTZ,
    replaced_by_id   BIGINT       REFERENCES refresh_tokens(id),
    created_ip       INET,
    user_agent       VARCHAR(300),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_refresh_principal ON refresh_tokens (principal_type, principal_id) WHERE revoked_at IS NULL;
CREATE INDEX idx_refresh_family ON refresh_tokens (family_id);

CREATE TABLE action_tokens (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    principal_type   VARCHAR(10)  NOT NULL CHECK (principal_type IN ('STAFF','CUSTOMER')),
    principal_id     BIGINT       NOT NULL,
    purpose          VARCHAR(20)  NOT NULL CHECK (purpose IN ('VERIFY_EMAIL','INVITE','RESET_PASSWORD')),
    token_hash       CHAR(64)     NOT NULL UNIQUE,
    expires_at       TIMESTAMPTZ  NOT NULL,
    used_at          TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- =========================================================
-- Catalog
-- =========================================================
CREATE TABLE categories (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id   BIGINT       NOT NULL REFERENCES companies(id),
    name         VARCHAR(60)  NOT NULL,
    name_en      VARCHAR(60),
    sort_order   INT          NOT NULL DEFAULT 0,
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    deleted_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (company_id, id)
);
CREATE UNIQUE INDEX uq_categories_name ON categories (company_id, lower(name)) WHERE deleted_at IS NULL;
CREATE INDEX idx_categories_sort ON categories (company_id, sort_order) WHERE deleted_at IS NULL;

CREATE TABLE products (
    id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id            BIGINT        NOT NULL REFERENCES companies(id),
    category_id           BIGINT        NOT NULL,
    name                  VARCHAR(100)  NOT NULL,
    name_en               VARCHAR(100),
    description           VARCHAR(500),
    description_en        VARCHAR(500),
    sku                   VARCHAR(40),
    price_satang          BIGINT        NOT NULL CHECK (price_satang BETWEEN 0 AND 10000000),
    image_path            VARCHAR(255),
    is_available          BOOLEAN       NOT NULL DEFAULT TRUE,
    track_stock           BOOLEAN       NOT NULL DEFAULT FALSE,
    stock_qty             INT           NOT NULL DEFAULT 0 CHECK (stock_qty >= 0),
    low_stock_threshold   INT           NOT NULL DEFAULT 5 CHECK (low_stock_threshold >= 0),
    sort_order            INT           NOT NULL DEFAULT 0,
    deleted_at            TIMESTAMPTZ,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version               INT           NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, category_id) REFERENCES categories (company_id, id)
);
CREATE INDEX idx_products_category ON products (company_id, category_id, sort_order) WHERE deleted_at IS NULL;
CREATE INDEX idx_products_low_stock ON products (company_id) WHERE track_stock AND deleted_at IS NULL AND stock_qty <= low_stock_threshold;
CREATE INDEX idx_products_name_trgm ON products USING gin (name gin_trgm_ops);
CREATE UNIQUE INDEX uq_products_sku ON products (company_id, sku) WHERE sku IS NOT NULL AND deleted_at IS NULL;

CREATE TABLE option_groups (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id   BIGINT       NOT NULL REFERENCES companies(id),
    product_id   BIGINT       NOT NULL,
    name         VARCHAR(60)  NOT NULL,
    name_en      VARCHAR(60),
    min_select   SMALLINT     NOT NULL DEFAULT 0,
    max_select   SMALLINT     NOT NULL DEFAULT 1,
    sort_order   INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id) ON DELETE CASCADE,
    CHECK (min_select >= 0 AND max_select >= 1 AND min_select <= max_select)
);
CREATE INDEX idx_option_groups_product ON option_groups (company_id, product_id);

CREATE TABLE options (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    option_group_id      BIGINT       NOT NULL,
    name                 VARCHAR(60)  NOT NULL,
    name_en              VARCHAR(60),
    price_delta_satang   BIGINT       NOT NULL DEFAULT 0 CHECK (price_delta_satang BETWEEN 0 AND 10000000),
    is_available         BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order           INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, option_group_id) REFERENCES option_groups (company_id, id) ON DELETE CASCADE
);
CREATE INDEX idx_options_group ON options (company_id, option_group_id);

-- =========================================================
-- Stock
-- =========================================================
CREATE TABLE stock_movements (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    product_id           BIGINT       NOT NULL,
    qty_change           INT          NOT NULL CHECK (qty_change <> 0),
    qty_after            INT          NOT NULL CHECK (qty_after >= 0),
    reason               VARCHAR(20)  NOT NULL CHECK (reason IN ('ORDER_ACCEPTED','ORDER_CANCELLED','RESTOCK','ADJUST')),
    order_id             BIGINT,
    note                 VARCHAR(200),
    created_by_user_id   BIGINT       REFERENCES users(id),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id),
    CHECK (reason <> 'ADJUST' OR note IS NOT NULL)
);
CREATE INDEX idx_stock_mv_product_time ON stock_movements (company_id, product_id, created_at);
CREATE INDEX idx_stock_mv_time ON stock_movements (company_id, created_at DESC);

-- =========================================================
-- Tables (Type B)
-- =========================================================
CREATE TABLE dining_tables (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id         BIGINT       NOT NULL REFERENCES companies(id),
    name               VARCHAR(30)  NOT NULL,
    seats              SMALLINT     CHECK (seats BETWEEN 1 AND 50),
    qr_token           VARCHAR(43)  NOT NULL UNIQUE,                -- 32 bytes base64url
    ordering_enabled   BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order         INT          NOT NULL DEFAULT 0,
    deleted_at         TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (company_id, id)
);
CREATE UNIQUE INDEX uq_tables_name ON dining_tables (company_id, lower(name)) WHERE deleted_at IS NULL;

-- =========================================================
-- Bills / Orders
-- =========================================================
CREATE TABLE bills (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id          BIGINT       NOT NULL REFERENCES companies(id),
    public_token        VARCHAR(32)  NOT NULL UNIQUE,              -- ใช้ใน URL ลูกค้า
    bill_type           VARCHAR(10)  NOT NULL CHECK (bill_type IN ('QUEUE','TABLE')),
    table_id            BIGINT,
    customer_id         BIGINT,
    guest_id            UUID,
    status              VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED','VOID')),
    payment_status      VARCHAR(10)  NOT NULL DEFAULT 'UNPAID' CHECK (payment_status IN ('UNPAID','PENDING','PAID')),
    preferred_payment_method VARCHAR(15) CHECK (preferred_payment_method IN ('CASH','PROMPTPAY','BANK_TRANSFER')),
    subtotal_satang     BIGINT       NOT NULL DEFAULT 0 CHECK (subtotal_satang >= 0),
    points_redeemed     INT          NOT NULL DEFAULT 0 CHECK (points_redeemed >= 0),
    discount_satang     BIGINT       NOT NULL DEFAULT 0 CHECK (discount_satang >= 0),
    total_satang        BIGINT       NOT NULL DEFAULT 0 CHECK (total_satang >= 0),
    bill_requested_at   TIMESTAMPTZ,
    opened_by_user_id   BIGINT       REFERENCES users(id),
    opened_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    paid_at             TIMESTAMPTZ,
    closed_at           TIMESTAMPTZ,
    void_reason         VARCHAR(200),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version             INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, table_id)    REFERENCES dining_tables (company_id, id),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CHECK ((bill_type = 'TABLE') = (table_id IS NOT NULL)),
    CHECK (total_satang = subtotal_satang - discount_satang)
);
CREATE UNIQUE INDEX uq_bills_open_table ON bills (table_id) WHERE status = 'OPEN' AND bill_type = 'TABLE';
CREATE INDEX idx_bills_company_status ON bills (company_id, status, opened_at DESC);
CREATE INDEX idx_bills_customer ON bills (company_id, customer_id, opened_at DESC) WHERE customer_id IS NOT NULL;
CREATE INDEX idx_bills_guest ON bills (company_id, guest_id, opened_at DESC) WHERE guest_id IS NOT NULL;

CREATE TABLE orders (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    bill_id              BIGINT       NOT NULL,
    public_token         VARCHAR(32)  NOT NULL UNIQUE,
    channel              VARCHAR(10)  NOT NULL CHECK (channel IN ('QUEUE','TABLE')),
    queue_no             VARCHAR(8),                                 -- Type A เท่านั้น เช่น A001
    business_date        DATE         NOT NULL,
    table_id             BIGINT,
    round_no             SMALLINT,                                   -- Type B: รอบที่ในบิล
    customer_id          BIGINT,
    guest_id             UUID,
    guest_name           VARCHAR(40),
    guest_phone          VARCHAR(10),
    guest_email          CITEXT,
    locale               VARCHAR(5)   NOT NULL DEFAULT 'th',
    note                 VARCHAR(200),
    status               VARCHAR(12)  NOT NULL DEFAULT 'PLACED'
                         CHECK (status IN ('PLACED','PREPARING','READY','SERVED','COMPLETED','CANCELLED')),
    subtotal_satang      BIGINT       NOT NULL CHECK (subtotal_satang >= 0),
    stock_deducted       BOOLEAN      NOT NULL DEFAULT FALSE,
    cancelled_reason     VARCHAR(200),
    placed_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    accepted_at          TIMESTAMPTZ,
    accepted_by_user_id  BIGINT       REFERENCES users(id),
    ready_at             TIMESTAMPTZ,
    finished_at          TIMESTAMPTZ,                                -- COMPLETED/SERVED
    cancelled_at         TIMESTAMPTZ,
    cancelled_by_user_id BIGINT       REFERENCES users(id),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version              INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, bill_id)     REFERENCES bills (company_id, id),
    FOREIGN KEY (company_id, table_id)    REFERENCES dining_tables (company_id, id),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CHECK ((channel = 'QUEUE') = (queue_no IS NOT NULL)),
    CHECK ((channel = 'TABLE') = (table_id IS NOT NULL)),
    CHECK (channel = 'QUEUE' AND status IN ('PLACED','PREPARING','READY','COMPLETED','CANCELLED')
        OR channel = 'TABLE' AND status IN ('PLACED','PREPARING','SERVED','CANCELLED'))
);
CREATE UNIQUE INDEX uq_orders_queue_no ON orders (company_id, business_date, queue_no) WHERE queue_no IS NOT NULL;
CREATE INDEX idx_orders_board ON orders (company_id, status, placed_at)
    WHERE status IN ('PLACED','PREPARING','READY');                -- query ของ board
CREATE INDEX idx_orders_bill ON orders (company_id, bill_id);
CREATE INDEX idx_orders_history ON orders (company_id, placed_at DESC, id DESC);

CREATE TABLE order_items (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id             BIGINT        NOT NULL REFERENCES companies(id),
    order_id               BIGINT        NOT NULL,
    product_id             BIGINT        NOT NULL,
    product_name           VARCHAR(100)  NOT NULL,               -- snapshot
    product_name_en        VARCHAR(100),
    unit_price_satang      BIGINT        NOT NULL CHECK (unit_price_satang >= 0),
    options_total_satang   BIGINT        NOT NULL DEFAULT 0 CHECK (options_total_satang >= 0),
    quantity               SMALLINT      NOT NULL CHECK (quantity BETWEEN 1 AND 99),
    line_total_satang      BIGINT        NOT NULL CHECK (line_total_satang >= 0),
    note                   VARCHAR(200),
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, order_id)   REFERENCES orders (company_id, id),
    FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id),
    CHECK (line_total_satang = (unit_price_satang + options_total_satang) * quantity)
);
CREATE INDEX idx_order_items_order ON order_items (company_id, order_id);

CREATE TABLE order_item_options (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    order_item_id        BIGINT       NOT NULL,
    option_id            BIGINT       NOT NULL,
    group_name           VARCHAR(60)  NOT NULL,                  -- snapshot
    option_name          VARCHAR(60)  NOT NULL,
    option_name_en       VARCHAR(60),
    price_delta_satang   BIGINT       NOT NULL CHECK (price_delta_satang >= 0),
    FOREIGN KEY (company_id, order_item_id) REFERENCES order_items (company_id, id),
    FOREIGN KEY (company_id, option_id)     REFERENCES options (company_id, id)
);
CREATE INDEX idx_order_item_options_item ON order_item_options (company_id, order_item_id);

-- stock_movements.order_id อ้าง orders หลังสร้างตาราง orders แล้ว
ALTER TABLE stock_movements
    ADD FOREIGN KEY (company_id, order_id) REFERENCES orders (company_id, id);

-- =========================================================
-- Payments / Receipts
-- =========================================================
CREATE TABLE payments (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id             BIGINT       NOT NULL REFERENCES companies(id),
    bill_id                BIGINT       NOT NULL,
    method                 VARCHAR(15)  NOT NULL CHECK (method IN ('CASH','PROMPTPAY','BANK_TRANSFER')),
    amount_satang          BIGINT       NOT NULL CHECK (amount_satang >= 0),
    status                 VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PAID','REJECTED','VOIDED')),
    cash_received_satang   BIGINT       CHECK (cash_received_satang >= 0),
    change_satang          BIGINT       CHECK (change_satang >= 0),
    slip_path              VARCHAR(255),
    slip_uploaded_at       TIMESTAMPTZ,
    created_by_type        VARCHAR(10)  NOT NULL CHECK (created_by_type IN ('GUEST','CUSTOMER','STAFF')),
    created_by_user_id     BIGINT       REFERENCES users(id),
    confirmed_by_user_id   BIGINT       REFERENCES users(id),
    confirmed_at           TIMESTAMPTZ,
    rejected_by_user_id    BIGINT       REFERENCES users(id),
    rejected_at            TIMESTAMPTZ,
    reject_reason          VARCHAR(200),
    voided_by_user_id      BIGINT       REFERENCES users(id),
    voided_at              TIMESTAMPTZ,
    void_reason            VARCHAR(200),
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version                INT          NOT NULL DEFAULT 0,
    UNIQUE (company_id, id),
    FOREIGN KEY (company_id, bill_id) REFERENCES bills (company_id, id),
    CHECK (method <> 'CASH' OR status <> 'PAID' OR cash_received_satang >= amount_satang),
    CHECK (status <> 'PAID'     OR (confirmed_by_user_id IS NOT NULL AND confirmed_at IS NOT NULL)),
    CHECK (status <> 'REJECTED' OR (reject_reason IS NOT NULL AND rejected_at IS NOT NULL)),
    CHECK (status <> 'VOIDED'   OR (void_reason IS NOT NULL AND voided_at IS NOT NULL))
);
CREATE UNIQUE INDEX uq_payments_active_per_bill ON payments (bill_id) WHERE status IN ('PENDING','PAID');
CREATE INDEX idx_payments_pending ON payments (company_id, created_at) WHERE status = 'PENDING';
CREATE INDEX idx_payments_history ON payments (company_id, created_at DESC, id DESC);

CREATE TABLE receipts (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id    BIGINT       NOT NULL REFERENCES companies(id),
    bill_id       BIGINT       NOT NULL,
    payment_id    BIGINT       NOT NULL,
    receipt_no    VARCHAR(20)  NOT NULL,                         -- 2026-000123
    issued_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    snapshot      JSONB        NOT NULL,
    print_count   INT          NOT NULL DEFAULT 0,
    voided_at     TIMESTAMPTZ,
    FOREIGN KEY (company_id, bill_id)    REFERENCES bills (company_id, id),
    FOREIGN KEY (company_id, payment_id) REFERENCES payments (company_id, id),
    UNIQUE (company_id, receipt_no),
    UNIQUE (payment_id)
);
CREATE INDEX idx_receipts_bill ON receipts (company_id, bill_id);

-- =========================================================
-- Points
-- =========================================================
CREATE TABLE point_transactions (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    customer_id          BIGINT       NOT NULL,
    bill_id              BIGINT,
    payment_id           BIGINT,                                     -- EARN: payment ที่ทำให้ bill PAID
    type                 VARCHAR(10)  NOT NULL CHECK (type IN ('EARN','REDEEM','REVERSAL','ADJUST')),
    points               INT          NOT NULL CHECK (points <> 0),      -- + เพิ่ม, − ลด
    balance_after        INT          NOT NULL CHECK (balance_after >= 0),
    note                 VARCHAR(200),
    created_by_user_id   BIGINT       REFERENCES users(id),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    FOREIGN KEY (company_id, bill_id)     REFERENCES bills (company_id, id),
    FOREIGN KEY (company_id, payment_id)  REFERENCES payments (company_id, id),
    CHECK (type <> 'EARN' OR payment_id IS NOT NULL)
);
CREATE UNIQUE INDEX uq_points_earn_per_payment ON point_transactions (payment_id) WHERE type = 'EARN';
CREATE INDEX idx_points_customer ON point_transactions (company_id, customer_id, created_at DESC);

-- =========================================================
-- Numbering
-- =========================================================
CREATE TABLE counters (
    company_id   BIGINT       NOT NULL REFERENCES companies(id),
    scope        VARCHAR(10)  NOT NULL CHECK (scope IN ('QUEUE','RECEIPT')),
    period_key   VARCHAR(10)  NOT NULL,                          -- QUEUE: 2026-12-12, RECEIPT: 2026
    last_value   INT          NOT NULL,
    PRIMARY KEY (company_id, scope, period_key)
);

-- =========================================================
-- Reports (precomputed)
-- =========================================================
CREATE TABLE daily_sales (
    company_id          BIGINT  NOT NULL REFERENCES companies(id),
    business_date       DATE    NOT NULL,
    bill_count          INT     NOT NULL DEFAULT 0,
    order_count         INT     NOT NULL DEFAULT 0,
    items_sold          INT     NOT NULL DEFAULT 0,
    gross_satang        BIGINT  NOT NULL DEFAULT 0,
    discount_satang     BIGINT  NOT NULL DEFAULT 0,
    net_satang          BIGINT  NOT NULL DEFAULT 0,
    cash_satang         BIGINT  NOT NULL DEFAULT 0,
    promptpay_satang    BIGINT  NOT NULL DEFAULT 0,
    transfer_satang     BIGINT  NOT NULL DEFAULT 0,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (company_id, business_date)
);

CREATE TABLE daily_product_sales (
    company_id      BIGINT       NOT NULL REFERENCES companies(id),
    business_date   DATE         NOT NULL,
    product_id      BIGINT       NOT NULL,
    product_name    VARCHAR(100) NOT NULL,
    quantity        INT          NOT NULL DEFAULT 0,
    net_satang      BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (company_id, business_date, product_id)
);
CREATE INDEX idx_dps_product ON daily_product_sales (company_id, product_id, business_date);

-- =========================================================
-- Platform: outbox / audit
-- =========================================================
CREATE TABLE notification_outbox (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id        BIGINT       REFERENCES companies(id),
    channel           VARCHAR(10)  NOT NULL DEFAULT 'EMAIL' CHECK (channel IN ('EMAIL')),
    template          VARCHAR(50)  NOT NULL,
    recipient         VARCHAR(254) NOT NULL,
    locale            VARCHAR(5)   NOT NULL DEFAULT 'th',
    payload           JSONB        NOT NULL,
    status            VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SENT','FAILED','DEAD')),
    attempts          SMALLINT     NOT NULL DEFAULT 0,
    next_attempt_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_error        VARCHAR(1000),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at           TIMESTAMPTZ
);
CREATE INDEX idx_outbox_due ON notification_outbox (next_attempt_at) WHERE status IN ('PENDING','FAILED');

CREATE TABLE audit_logs (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id    BIGINT       REFERENCES companies(id),
    actor_type    VARCHAR(12)  NOT NULL CHECK (actor_type IN ('STAFF','SUPER_ADMIN','CUSTOMER','GUEST','SYSTEM')),
    actor_id      BIGINT,
    action        VARCHAR(50)  NOT NULL,                          -- LOGIN_SUCCESS, PAYMENT_CONFIRMED, COMPANY_SUSPENDED, ...
    entity_type   VARCHAR(30),
    entity_id     BIGINT,
    detail        JSONB,
    ip            INET,
    user_agent    VARCHAR(300),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_company_time ON audit_logs (company_id, created_at DESC);
CREATE INDEX idx_audit_actor ON audit_logs (actor_type, actor_id, created_at DESC);
