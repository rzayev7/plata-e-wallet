"use client";

import { useState } from "react";
import { WalletIcon } from "lucide-react";
import Link from "next/link";

import { TransactionList } from "@/components/plata/transaction-list";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useAccounts } from "@/hooks/use-accounts";
import { messageOf } from "@/lib/api-client";
import { formatMinor } from "@/lib/money";

/**
 * History is per account, so this picks one and hands it to the list.
 *
 * There is deliberately no "all accounts" view. The backend has no endpoint for
 * one, and faking it by merging pages from several accounts in the browser
 * would page incorrectly — the newest twenty of each is not the newest twenty
 * overall.
 */
export function ActivityView() {
  const { data: accounts, isPending, isError, error, refetch } = useAccounts();
  const [selectedId, setSelectedId] = useState<string | null>(null);

  if (isPending) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-10 w-64 rounded-lg" />
        <Skeleton className="h-48 rounded-xl" />
      </div>
    );
  }

  if (isError) {
    return (
      <Alert variant="destructive">
        <AlertTitle>Could not load your accounts</AlertTitle>
        <AlertDescription className="flex flex-col items-start gap-2">
          {messageOf(error)}
          <Button variant="outline" size="sm" onClick={() => refetch()}>
            Try again
          </Button>
        </AlertDescription>
      </Alert>
    );
  }

  if (!accounts || accounts.length === 0) {
    return (
      <Card>
        <CardContent className="flex flex-col items-center gap-3 py-12 text-center">
          <span className="grid size-10 place-items-center rounded-full bg-muted text-muted-foreground">
            <WalletIcon className="size-5" />
          </span>
          <div className="space-y-1">
            <p className="font-medium">No accounts yet</p>
            <p className="text-sm text-muted-foreground">
              Open an account and its activity will appear here.
            </p>
          </div>
          <Button render={<Link href="/dashboard" />}>Go to accounts</Button>
        </CardContent>
      </Card>
    );
  }

  /*
   * Defaulting in render rather than in an effect: the first account is known
   * as soon as the query resolves, so there is no state to synchronise and no
   * frame rendered with nothing selected.
   */
  const selected = accounts.find((account) => account.id === selectedId) ?? accounts[0];

  return (
    <div className="space-y-6">
      {accounts.length > 1 && (
        <Tabs value={selected.id} onValueChange={setSelectedId}>
          <TabsList>
            {accounts.map((account) => (
              <TabsTrigger key={account.id} value={account.id}>
                {account.name}
              </TabsTrigger>
            ))}
          </TabsList>
        </Tabs>
      )}

      <div className="flex items-baseline justify-between gap-4">
        <h2 className="text-sm font-medium text-muted-foreground">{selected.name}</h2>
        <p className="text-sm tabular-nums text-muted-foreground">
          Balance {formatMinor(selected.balanceMinor, selected.currency)}
        </p>
      </div>

      {/* Keyed so switching accounts remounts the list instead of showing the
          previous account's rows while the new query loads. */}
      <TransactionList key={selected.id} account={selected} />
    </div>
  );
}
