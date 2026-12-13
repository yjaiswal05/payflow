CREATE TABLE IF NOT EXISTS public.outbox_events (
    id UUID NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'outbox_events_pkey'
          AND conrelid = 'public.outbox_events'::regclass
    ) THEN
        ALTER TABLE public.outbox_events ADD CONSTRAINT outbox_events_pkey PRIMARY KEY (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_outbox_attempts'
          AND conrelid = 'public.outbox_events'::regclass
    ) THEN
        ALTER TABLE public.outbox_events ADD CONSTRAINT chk_outbox_attempts CHECK (attempts >= 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_outbox_status'
          AND conrelid = 'public.outbox_events'::regclass
    ) THEN
        ALTER TABLE public.outbox_events
            ADD CONSTRAINT chk_outbox_status
            CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED'));
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS idx_outbox_pending_events
    ON public.outbox_events USING btree (status, next_attempt_at, created_at);
