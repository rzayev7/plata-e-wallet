/**
 * Mirrors {@code Account.MAX_NAME_LENGTH} and the `name` column in migration V13.
 *
 * Enforced in the browser only to stop the customer typing past the limit and
 * being told off on submit; the backend is still the thing that decides.
 */
export const MAX_ACCOUNT_NAME_LENGTH = 60;
