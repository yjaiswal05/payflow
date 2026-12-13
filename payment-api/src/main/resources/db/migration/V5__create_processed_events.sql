CREATE TABLE IF NOT EXISTS public.processed_events (
    event_id UUID NOT NULL,
    payment_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'processed_events_pkey'
          AND conrelid = 'public.processed_events'::regclass
    ) THEN
        ALTER TABLE public.processed_events
            ADD CONSTRAINT processed_events_pkey PRIMARY KEY (event_id);
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS idx_processed_events_payment_id
    ON public.processed_events USING btree (payment_id);
