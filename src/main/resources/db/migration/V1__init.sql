CREATE TABLE categories (
    id BIGSERIAL PRIMARY KEY,
    parent_id BIGINT REFERENCES categories(id),
    name VARCHAR(120) NOT NULL,
    slug VARCHAR(140) NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uq_categories_slug_active
    ON categories(slug)
    WHERE is_deleted = FALSE;

CREATE TABLE products (
    id BIGSERIAL PRIMARY KEY,
    category_id BIGINT NOT NULL REFERENCES categories(id),
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(220) NOT NULL,
    brand VARCHAR(120),
    description TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_products_status CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED'))
);

CREATE UNIQUE INDEX uq_products_slug_active
    ON products(slug)
    WHERE is_deleted = FALSE;

CREATE TABLE product_variants (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id),
    sku_code VARCHAR(80) NOT NULL UNIQUE,
    price NUMERIC(19, 4) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'INR',
    attributes JSONB NOT NULL DEFAULT '{}'::jsonb,
    stock_quantity INT NOT NULL DEFAULT 0,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_variant_price_non_negative CHECK (price >= 0),
    CONSTRAINT chk_variant_stock_non_negative CHECK (stock_quantity >= 0)
);

CREATE TABLE product_price_history (
    id BIGSERIAL PRIMARY KEY,
    variant_id BIGINT NOT NULL REFERENCES product_variants(id),
    old_price NUMERIC(19, 4) NOT NULL,
    new_price NUMERIC(19, 4) NOT NULL,
    currency CHAR(3) NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    changed_by VARCHAR(100)
);

CREATE INDEX idx_categories_parent_id
    ON categories(parent_id)
    WHERE is_deleted = FALSE;

CREATE INDEX idx_products_category_id
    ON products(category_id)
    WHERE is_deleted = FALSE;

CREATE INDEX idx_products_brand
    ON products(brand)
    WHERE is_deleted = FALSE;

CREATE INDEX idx_variants_product_id
    ON product_variants(product_id)
    WHERE is_deleted = FALSE;

CREATE INDEX idx_variants_price
    ON product_variants(price)
    WHERE is_deleted = FALSE;

CREATE INDEX idx_variants_attributes_gin
    ON product_variants USING GIN (attributes);

CREATE INDEX idx_price_history_variant_id
    ON product_price_history(variant_id);

CREATE INDEX idx_price_history_changed_at
    ON product_price_history(changed_at);