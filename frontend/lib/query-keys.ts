/** One place for every TanStack Query key, so invalidation can't drift. */
export const queryKeys = {
  accounts: ["accounts"] as const,

  /*
   * Nested under a prefix so that invalidating ["transactions"] clears every
   * account's history at once — which is what a transfer needs, since it
   * changes the history of two accounts, only one of which is the caller's.
   */
  transactions: ["transactions"] as const,
  transactionsFor: (accountId: string) => ["transactions", accountId] as const,
};
