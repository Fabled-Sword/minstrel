// The account-form rules every password field shares (sign-up, reset,
// Settings › Account, Admin › Users). The server enforces the same minimum
// (password_too_short); the field's minlength only saves a round trip.

export const PASSWORD_MIN_LENGTH = 8;

/** The hint under a new-password field. */
export const PASSWORD_HINT = `At least ${PASSWORD_MIN_LENGTH} characters.`;

/** Said when a password and its confirmation differ. */
export const PASSWORDS_DIFFER = 'Passwords do not match.';
