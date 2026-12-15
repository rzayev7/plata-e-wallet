"use client";

import { useInfiniteQuery } from "@tanstack/react-query";

import { api } from "@/lib/api-client";
import { queryKeys } from "@/lib/query-keys";
import type { PageResponse, TransactionHistoryItemDto } from "@/types/api";

const PAGE_SIZE = 20;

/**
 * One account's history, newest first, loaded a page at a time.
 *
 * An infinite query rather than a paged one because a statement reads as a
 * single list: "load more" appends, where page numbers would make the reader
 * keep track of where they are.
 */
export function useTransactions(accountId: string | undefined) {
  return useInfiniteQuery({
    queryKey: queryKeys.transactionsFor(accountId ?? "none"),
    enabled: Boolean(accountId),
    initialPageParam: 0,
    queryFn: ({ pageParam }) =>
      api<PageResponse<TransactionHistoryItemDto>>(
        `/accounts/${accountId}/transactions?page=${pageParam}&size=${PAGE_SIZE}`,
      ),
    getNextPageParam: (lastPage) => (lastPage.last ? undefined : lastPage.page + 1),
  });
}

/** Flattens the loaded pages into the list a component actually renders. */
export function flattenTransactions(
  pages: PageResponse<TransactionHistoryItemDto>[] | undefined,
): TransactionHistoryItemDto[] {
  return (pages ?? []).flatMap((page) => page.content);
}
