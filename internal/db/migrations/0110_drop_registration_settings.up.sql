-- An account needs an invite from an admin; the first account needs the
-- setup token from the server log. There is no open registration, so the
-- setting that would have chosen between the two is gone.
DROP TABLE registration_settings;
