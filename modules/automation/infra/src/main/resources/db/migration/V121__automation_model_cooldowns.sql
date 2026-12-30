CREATE TABLE public.model_cooldowns (
    model    text                     NOT NULL,
    until_at timestamp with time zone NOT NULL,
    since_at timestamp with time zone NOT NULL,
    PRIMARY KEY (model)
);

SELECT public.histmersion_log_writes_on('model_cooldowns');
