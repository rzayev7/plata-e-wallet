"use client";

import {
  ArrowDownLeftIcon,
  ArrowUpRightIcon,
  HistoryIcon,
  ScaleIcon,
  SendIcon,
} from "lucide-react";
import type { LucideIcon } from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { flattenTransactions, useTransactions } from "@/hooks/use-transactions";
import { messageOf } from "@/lib/api-client";
import { formatMinorPlain } from "@/lib/money";
import type { Account, TransactionHistoryItemDto, TransactionType } from "@/types/api";

/*
 * How each kind of movement is presented. `TRANSFER` has no fixed icon or verb
 * because the same transfer is money leaving for one account and money arriving
 * for the other — so it is resolved from the entry's direction instead.
 */
const LABELS: Record<TransactionType, string> = {
  DEPOSIT: "Added",
  WITHDRAWAL: "Withdrawn",
  TRANSFER: "Transfer",
  OPENING_ADJUSTMENT: "Opening balance",
};

function iconFor(item: TransactionHistoryItemDto): LucideIcon {
  if (item.type === "TRANSFER") {
    return item.direction === "CREDIT" ? ArrowDownLeftIcon : SendIcon;
  }
  if (item.type === "OPENING_ADJUSTMENT") {
    return ScaleIcon;
  }
  return item.type === "DEPOSIT" ? ArrowDownLeftIcon : ArrowUpRightIcon;
}

function descriptionOf(item: TransactionHistoryItemDto): string {
  if (item.type !== "TRANSFER") {
    return LABELS[item.type];
  }
  return item.direction === "CREDIT" ? "Received" : "Sent";
}

/* A fixed locale, so the server and the browser render the same string. */
const DATE_FORMAT = new Intl.DateTimeFormat("en-US", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
});

function formatDate(iso: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? "—" : DATE_FORMAT.format(date);
}

/** The last 4 characters of a UUID: enough to recognise, short enough to scan. */
function shortId(id: string): string {
  return `…${id.slice(-4)}`;
}

export function TransactionList({ account }: { account: Account }) {
  const { data, isPending, isError, error, refetch, fetchNextPage, hasNextPage, isFetchingNextPage } =
    useTransactions(account.id);

  const transactions = flattenTransactions(data?.pages);

  if (isPending) {
    return (
      <div className="space-y-2">
        <Skeleton className="h-12 rounded-lg" />
        <Skeleton className="h-12 rounded-lg" />
        <Skeleton className="h-12 rounded-lg" />
      </div>
    );
  }

  if (isError) {
    return (
      <Alert variant="destructive">
        <AlertTitle>Could not load this account&apos;s activity</AlertTitle>
        <AlertDescription className="flex flex-col items-start gap-2">
          {messageOf(error)}
          <Button variant="outline" size="sm" onClick={() => refetch()}>
            Try again
          </Button>
        </AlertDescription>
      </Alert>
    );
  }

  if (transactions.length === 0) {
    return (
      <Card>
        <CardContent className="flex flex-col items-center gap-3 py-12 text-center">
          <span className="grid size-10 place-items-center rounded-full bg-muted text-muted-foreground">
            <HistoryIcon className="size-5" />
          </span>
          <div className="space-y-1">
            <p className="font-medium">Nothing here yet</p>
            <p className="text-sm text-muted-foreground">
              Add money or send a transfer and it will show up here.
            </p>
          </div>
        </CardContent>
      </Card>
    );
  }

  return (
    <div className="space-y-4">
      <Card className="py-0">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Movement</TableHead>
              <TableHead className="hidden sm:table-cell">Reference</TableHead>
              <TableHead className="hidden md:table-cell">Counterparty</TableHead>
              <TableHead className="text-right">Amount</TableHead>
            </TableRow>
          </TableHeader>

          <TableBody>
            {transactions.map((item) => {
              const Icon = iconFor(item);
              const incoming = item.direction === "CREDIT";

              return (
                <TableRow key={item.entryId}>
                  <TableCell>
                    <div className="flex items-center gap-3">
                      <span className="grid size-8 shrink-0 place-items-center rounded-full bg-muted text-muted-foreground">
                        <Icon className="size-4" />
                      </span>
                      <div className="min-w-0">
                        <p className="font-medium">{descriptionOf(item)}</p>
                        <p className="text-xs text-muted-foreground">{formatDate(item.createdAt)}</p>
                      </div>
                    </div>
                  </TableCell>

                  <TableCell className="hidden max-w-[16rem] truncate text-muted-foreground sm:table-cell">
                    {item.reference ?? "—"}
                  </TableCell>

                  <TableCell className="hidden font-mono text-xs text-muted-foreground md:table-cell">
                    {/* Deposits and withdrawals balance against the platform itself. */}
                    {item.counterpartyAccountId ? shortId(item.counterpartyAccountId) : "Plata"}
                  </TableCell>

                  <TableCell
                    className={`text-right font-medium tabular-nums ${
                      incoming ? "text-emerald-600 dark:text-emerald-400" : ""
                    }`}
                  >
                    {/* The sign is the clearest statement of direction, so it leads. */}
                    {incoming ? "+" : "−"}
                    {formatMinorPlain(item.amount)}
                    <span className="ml-1 text-xs font-normal text-muted-foreground">
                      {item.currency}
                    </span>
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </Card>

      {hasNextPage && (
        <div className="flex justify-center">
          <Button
            variant="outline"
            size="sm"
            onClick={() => fetchNextPage()}
            disabled={isFetchingNextPage}
          >
            {isFetchingNextPage ? "Loading…" : "Load more"}
          </Button>
        </div>
      )}
    </div>
  );
}
