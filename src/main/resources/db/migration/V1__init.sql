CREATE TABLE cards (
    id          UUID PRIMARY KEY,
    deck        TEXT NOT NULL,
    file_path   TEXT NOT NULL,
    question    TEXT NOT NULL,
    answer      TEXT NOT NULL,
    tags        TEXT[] NOT NULL DEFAULT '{}',
    suspended   BOOLEAN NOT NULL DEFAULT FALSE,
    archived    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE review_states (
    card_id           UUID PRIMARY KEY REFERENCES cards(id),
    repetition        INT NOT NULL DEFAULT 0,
    interval_days     INT NOT NULL DEFAULT 0,
    ease_factor       NUMERIC(4,2) NOT NULL DEFAULT 2.50,
    next_review_date  DATE NOT NULL
);

CREATE TABLE review_logs (
    id           BIGSERIAL PRIMARY KEY,
    card_id      UUID NOT NULL REFERENCES cards(id),
    reviewed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    grade        INT NOT NULL CHECK (grade BETWEEN 0 AND 5),
    interval_days    INT NOT NULL,
    ease_factor      NUMERIC(4,2) NOT NULL,
    next_review_date DATE NOT NULL
);

CREATE INDEX idx_review_states_next ON review_states(next_review_date);
CREATE INDEX idx_review_logs_card ON review_logs(card_id);
