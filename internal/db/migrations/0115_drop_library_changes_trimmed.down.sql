CREATE TABLE public.library_changes_trimmed (
    id boolean DEFAULT true NOT NULL,
    through bigint DEFAULT 0 NOT NULL,
    CONSTRAINT library_changes_trimmed_one_row CHECK (id)
);
INSERT INTO public.library_changes_trimmed (id, through) VALUES (true, 0);
ALTER TABLE ONLY public.library_changes_trimmed
    ADD CONSTRAINT library_changes_trimmed_pkey PRIMARY KEY (id);
