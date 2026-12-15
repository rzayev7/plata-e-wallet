"use client";

import { useState } from "react";
import {
  ArrowDownLeftIcon,
  ArrowUpRightIcon,
  MoreHorizontalIcon,
  PencilIcon,
  SendIcon,
  SnowflakeIcon,
  SunIcon,
  XCircleIcon,
} from "lucide-react";
import { toast } from "sonner";

import { AccountStatusBadge, canReceive, canSend } from "@/components/plata/account-status-badge";
import { CopyId } from "@/components/plata/copy-id";
import { MoveMoneyDialog, type MoveMoneyAction } from "@/components/plata/move-money-dialog";
import { RenameAccountDialog } from "@/components/plata/rename-account-dialog";
import { TransferDialog } from "@/components/plata/transfer-dialog";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useAccountLifecycle } from "@/hooks/use-accounts";
import { messageOf } from "@/lib/api-client";
import { formatMinorPlain } from "@/lib/money";
import type { Account } from "@/types/api";

export function AccountCard({ account }: { account: Account }) {
  const [moveMoney, setMoveMoney] = useState<MoveMoneyAction | null>(null);
  const [transferOpen, setTransferOpen] = useState(false);
  const [renameOpen, setRenameOpen] = useState(false);
  const lifecycle = useAccountLifecycle();

  const closed = account.status === "CLOSED";
  /* Only an empty account can be closed — the backend refuses otherwise, so the
     menu item is disabled rather than offered and then rejected. */
  const closable = !closed && account.balanceMinor === 0;

  function run(action: "freeze" | "unfreeze" | "close", success: string) {
    lifecycle.mutate(
      { accountId: account.id, action },
      {
        onSuccess: () => toast.success(success),
        onError: (error) => toast.error(messageOf(error)),
      },
    );
  }

  return (
    <>
      <Card className={closed ? "opacity-60" : undefined}>
        <CardHeader>
          <CardTitle className="truncate text-sm font-medium text-muted-foreground">
            {account.name}
          </CardTitle>
          <CardAction className="flex items-center gap-1">
            <AccountStatusBadge status={account.status} />

            <DropdownMenu>
              {/* Base UI composes through `render`, not `asChild`. */}
              <DropdownMenuTrigger
                render={<Button variant="ghost" size="icon" className="size-7" />}
                aria-label={`Manage ${account.name}`}
                disabled={lifecycle.isPending}
              >
                <MoreHorizontalIcon />
              </DropdownMenuTrigger>

              <DropdownMenuContent align="end">
                <DropdownMenuItem onSelect={() => setRenameOpen(true)} disabled={closed}>
                  <PencilIcon />
                  Rename
                </DropdownMenuItem>

                {account.status === "FROZEN" ? (
                  <DropdownMenuItem onSelect={() => run("unfreeze", "Account unfrozen")}>
                    <SunIcon />
                    Unfreeze
                  </DropdownMenuItem>
                ) : (
                  <DropdownMenuItem
                    onSelect={() => run("freeze", "Account frozen")}
                    disabled={closed}
                  >
                    <SnowflakeIcon />
                    Freeze
                  </DropdownMenuItem>
                )}

                <DropdownMenuSeparator />

                <DropdownMenuItem
                  variant="destructive"
                  disabled={!closable}
                  onSelect={() => run("close", "Account closed")}
                >
                  <XCircleIcon />
                  {closed ? "Closed" : closable ? "Close account" : "Close (empty it first)"}
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          </CardAction>
        </CardHeader>

        <CardContent className="space-y-1">
          <p className="text-3xl font-semibold tracking-tight tabular-nums">
            {formatMinorPlain(account.balanceMinor)}
            <span className="ml-1.5 text-base font-normal text-muted-foreground">{account.currency}</span>
          </p>
          <CopyId value={account.id} />
        </CardContent>

        <CardFooter className="gap-2">
          <Button variant="outline" size="sm" onClick={() => setMoveMoney("deposit")} disabled={!canReceive(account.status)}>
            <ArrowDownLeftIcon />
            Add
          </Button>
          <Button variant="outline" size="sm" onClick={() => setMoveMoney("withdraw")} disabled={!canSend(account.status)}>
            <ArrowUpRightIcon />
            Withdraw
          </Button>
          <Button size="sm" onClick={() => setTransferOpen(true)} disabled={!canSend(account.status)}>
            <SendIcon />
            Send
          </Button>
        </CardFooter>
      </Card>

      {moveMoney && (
        <MoveMoneyDialog
          account={account}
          action={moveMoney}
          open
          onOpenChange={(open) => !open && setMoveMoney(null)}
        />
      )}

      {/* Mounted only while open, so each dialog starts from a clean form. */}
      {transferOpen && <TransferDialog account={account} open onOpenChange={setTransferOpen} />}
      {renameOpen && <RenameAccountDialog account={account} open onOpenChange={setRenameOpen} />}
    </>
  );
}
