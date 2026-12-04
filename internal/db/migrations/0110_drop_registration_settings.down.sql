CREATE TABLE registration_settings (
    id boolean DEFAULT true NOT NULL PRIMARY KEY,
    mode text DEFAULT 'invite_only'::text NOT NULL,
    CONSTRAINT registration_settings_mode_check CHECK ((mode = ANY (ARRAY['invite_only'::text, 'open'::text]))),
    CONSTRAINT registration_settings_singleton CHECK ((id = true))
);
INSERT INTO registration_settings (id, mode) VALUES (true, 'invite_only');
