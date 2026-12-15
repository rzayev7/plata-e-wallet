/*
 * Mirrors of the Spring DTOs. Keep these in step with the Java records —
 * the swagger schema at http://localhost:8080/v3/api-docs is the source of truth.
 */

export type Currency = "AZN" | "USD" | "EUR";

export const CURRENCIES: readonly Currency[] = ["AZN", "USD", "EUR"] as const;

export type AccountStatus = "ACTIVE" | "FROZEN" | "CLOSED";

/** GET /accounts, POST /accounts/create — note `balance` is a MAJOR-unit string ("5.00"). */
export interface AccountResponseDto {
  id: string;
  name: string;
  currency: Currency;
  balance: string;
  status: AccountStatus;
}

/** POST /accounts/{id}/deposit and /withdraw — `balance` here is MINOR units (500). */
export interface BalanceResponseDto {
  accountId: string;
  transactionId: string;
  balance: number;
  currency: Currency;
}

/** POST /accounts/{sourceId}/transfer */
export interface TransferMoneyResponseDto {
  transactionId: string;
  amount: number;
  sourceAccId: string;
  destinationAccId: string;
  sourceAccBalance: number;
  destinationAccBalance: number;
}

/** The kinds of movement the ledger records. OPENING_ADJUSTMENT only exists in migrated data. */
export type TransactionType = "DEPOSIT" | "WITHDRAWAL" | "TRANSFER" | "OPENING_ADJUSTMENT";

/** Relative to the account being viewed: CREDIT raised its balance, DEBIT lowered it. */
export type EntryDirection = "DEBIT" | "CREDIT";

/**
 * One line of GET /accounts/{id}/transactions.
 *
 * `amount` is minor units and always positive — `direction` carries the sign.
 * `counterpartyAccountId` is null for deposits and withdrawals, whose other side is the
 * platform's own account.
 */
export interface TransactionHistoryItemDto {
  transactionId: string;
  entryId: string;
  type: TransactionType;
  direction: EntryDirection;
  amount: number;
  currency: Currency;
  counterpartyAccountId: string | null;
  reference: string | null;
  createdAt: string;
}

/** The envelope every paged endpoint returns: see common/web/PageResponse.java. */
export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}

/** Every error the backend produces: see common/exception/ErrorResponse.java */
export interface ErrorResponseDto {
  timestamp: string;
  status: number;
  error: string;
  message: string;
}

/** POST /customers/login and /customers/refresh */
export interface TokenPairDto {
  accessToken: string;
  refreshToken: string;
}

/**
 * The account shape the UI works with: one money representation (minor units)
 * everywhere, so no screen has to remember which endpoint returned what.
 */
export interface Account {
  id: string;
  name: string;
  currency: Currency;
  status: AccountStatus;
  balanceMinor: number;
}

/**
 * What we know about the signed-in customer. The backend has no
 * GET /customers/me yet, so this is assembled from the JWT subject plus the
 * email the customer typed at login. Replace with a real profile fetch once
 * the endpoint exists.
 */
export interface SessionProfile {
  customerId: string;
  email: string;
  firstName?: string;
  lastName?: string;
}
