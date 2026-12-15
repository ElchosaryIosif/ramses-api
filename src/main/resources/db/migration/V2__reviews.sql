-- ============================================================
-- Customer reviews, from verified buyers only
-- Flyway: V2__reviews.sql
--
-- Nobody can post a review without an invite. An invite is
-- emailed to the customer some days after their order is
-- marked SHIPPED; it holds a random token (only its SHA-256
-- is stored here) and lets them review each product in that
-- order once. Reviews wait for the shop to publish them.
-- ============================================================

-- When the order was first marked SHIPPED. Orders shipped before
-- this column existed stay NULL and are never sent an invite.
ALTER TABLE shop_order ADD COLUMN shipped_at timestamptz;

CREATE INDEX shop_order_shipped_at_idx ON shop_order (shipped_at) WHERE status = 'SHIPPED';

CREATE TABLE review_invite (
    order_id    uuid        NOT NULL REFERENCES shop_order (id) ON DELETE CASCADE,
    token_hash  text        NOT NULL,
    attempts    integer     NOT NULL DEFAULT 0,
    sent_at     timestamptz,
    expires_at  timestamptz NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (order_id),
    UNIQUE (token_hash)
);

CREATE TABLE review (
    id            uuid        NOT NULL DEFAULT gen_random_uuid(),
    order_id      uuid        NOT NULL REFERENCES shop_order (id) ON DELETE CASCADE,
    product_id    text        NOT NULL,
    product_name  text        NOT NULL,
    author        text        NOT NULL,
    rating        integer     NOT NULL,
    body          text        NOT NULL DEFAULT '',
    status        text        NOT NULL DEFAULT 'PENDING',
    reply         text        NOT NULL DEFAULT '',
    created_at    timestamptz NOT NULL DEFAULT now(),
    published_at  timestamptz,

    PRIMARY KEY (id),
    -- One review per product per order.
    UNIQUE (order_id, product_id),
    CHECK (rating BETWEEN 1 AND 5),
    CHECK (status IN ('PENDING', 'PUBLISHED', 'REJECTED'))
);

CREATE INDEX review_product_idx ON review (product_id, status, created_at DESC);
CREATE INDEX review_created_at_idx ON review (created_at DESC);
