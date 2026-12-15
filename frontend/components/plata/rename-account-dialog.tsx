"use client";

import { useState } from "react";
import { toast } from "sonner";

import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { useRenameAccount } from "@/hooks/use-accounts";
import { MAX_ACCOUNT_NAME_LENGTH } from "@/lib/accounts";
import { messageOf } from "@/lib/api-client";
import type { Account } from "@/types/api";

interface RenameAccountDialogProps {
  account: Account;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

export function RenameAccountDialog({ account, open, onOpenChange }: RenameAccountDialogProps) {
  const [name, setName] = useState(account.name);
  const rename = useRenameAccount();

  const trimmed = name.trim();
  const unchanged = trimmed === account.name;

  function submit() {
    if (!trimmed || unchanged) {
      return;
    }
    rename.mutate(
      { accountId: account.id, name: trimmed },
      {
        onSuccess: (updated) => {
          toast.success(`Renamed to ${updated.name}`);
          onOpenChange(false);
        },
      },
    );
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Rename account</DialogTitle>
          <DialogDescription>
            The name is for your reference. It does not change the account id or its history.
          </DialogDescription>
        </DialogHeader>

        {rename.isError && (
          <Alert variant="destructive">
            <AlertDescription>{messageOf(rename.error)}</AlertDescription>
          </Alert>
        )}

        <Field>
          <FieldLabel htmlFor="rename-account">Name</FieldLabel>
          <Input
            id="rename-account"
            value={name}
            autoFocus
            maxLength={MAX_ACCOUNT_NAME_LENGTH}
            onChange={(event) => setName(event.target.value)}
            onKeyDown={(event) => event.key === "Enter" && submit()}
          />
          <FieldDescription>Up to {MAX_ACCOUNT_NAME_LENGTH} characters.</FieldDescription>
        </Field>

        <DialogFooter>
          <Button variant="ghost" onClick={() => onOpenChange(false)} disabled={rename.isPending}>
            Cancel
          </Button>
          <Button onClick={submit} disabled={rename.isPending || !trimmed || unchanged}>
            {rename.isPending && <Spinner />}
            Save
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
