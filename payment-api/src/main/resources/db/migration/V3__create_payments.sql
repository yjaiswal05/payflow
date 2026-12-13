CREATE TABLE IF NOT EXISTS public.payments (
    id UUID NOT NULL,
    order_id VARCHAR(100) NOT NULL,
    user_id UUID NOT NULL,
    amount NUMERIC(19,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    idempotency_key VARCHAR(255)
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'payments_pkey'
          AND conrelid = 'public.payments'::regclass
    ) THEN
        ALTER TABLE public.payments ADD CONSTRAINT payments_pkey PRIMARY KEY (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_payment_amount'
          AND conrelid = 'public.payments'::regclass
    ) THEN
        ALTER TABLE public.payments ADD CONSTRAINT chk_payment_amount CHECK (amount > 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_payment_status'
          AND conrelid = 'public.payments'::regclass
    ) THEN
        ALTER TABLE public.payments
            ADD CONSTRAINT chk_payment_status
            CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCESS', 'FAILED'));
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS idx_payments_user_id
    ON public.payments USING btree (user_id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_idempotency_key
    ON public.payments USING btree (idempotency_key)
    WHERE idempotency_key IS NOT NULL;
