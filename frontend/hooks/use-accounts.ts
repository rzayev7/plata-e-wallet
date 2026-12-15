"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { api } from "@/lib/api-client";
import { majorStringToMinor } from "@/lib/money";
import { queryKeys } from "@/lib/query-keys";
import type {
  Account,
  AccountResponseDto,
  BalanceResponseDto,
  Currency,
  TransferMoneyResponseDto,
} from "@/types/api";

/*
 * `GET /accounts` reports the balance as a major-unit string while the money
 * endpoints answer in minor units. Normalising here means no component has to
 * care: the UI works in minor units throughout.
 */
function toAccount(dto: AccountResponseDto): Account {
  return {
    id: dto.id,
    name: dto.name,
    currency: dto.currency,
    status: dto.status,
    balanceMinor: majorStringToMinor(dto.balance),
  };
}

export function useAccounts() {
  return useQuery({
    queryKey: queryKeys.accounts,
    queryFn: async () => (await api<AccountResponseDto[]>("/accounts")).map(toAccount),
  });
}

export function useCreateAccount() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ currency, name }: { currency: Currency; name?: string }) =>
      api<AccountResponseDto>("/accounts/create", { method: "POST", body: { currency, name } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.accounts }),
  });
}

export interface MoneyMovement {
  accountId: string;
  /** Minor units — the only thing the backend accepts. */
  amount: number;
  reference?: string;
}

/**
 * Refreshes balances and history after money moves.
 *
 * Both are invalidated because a movement changes two things the UI shows: what
 * an account holds, and what happened to it. A transfer changes them for the
 * other side too, so every account's history is dropped rather than just this
 * account's.
 */
function useMoneyMutationSuccess() {
  const queryClient = useQueryClient();

  return () => {
    void queryClient.invalidateQueries({ queryKey: queryKeys.accounts });
    void queryClient.invalidateQueries({ queryKey: queryKeys.transactions });
  };
}

/**
 * A fresh key per attempt the *user* makes.
 *
 * Generated at call time rather than per render, so that two deliberate
 * deposits are two operations, while a single deposit that is retried — by the
 * token-refresh path in the proxy, or by the user hitting a button again on a
 * request that never answered — carries the key that makes it safe.
 */
function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

export function useDeposit() {
  const onSuccess = useMoneyMutationSuccess();

  return useMutation({
    mutationFn: ({ accountId, amount, reference }: MoneyMovement) =>
      api<BalanceResponseDto>(`/accounts/${accountId}/deposit`, {
        method: "POST",
        body: { amount, reference },
        idempotencyKey: newIdempotencyKey(),
      }),
    onSuccess,
  });
}

export function useWithdraw() {
  const onSuccess = useMoneyMutationSuccess();

  return useMutation({
    mutationFn: ({ accountId, amount, reference }: MoneyMovement) =>
      api<BalanceResponseDto>(`/accounts/${accountId}/withdraw`, {
        method: "POST",
        body: { amount, reference },
        idempotencyKey: newIdempotencyKey(),
      }),
    onSuccess,
  });
}

export interface TransferRequest extends MoneyMovement {
  destinationAccountId: string;
}

export function useTransfer() {
  const onSuccess = useMoneyMutationSuccess();

  return useMutation({
    mutationFn: ({ accountId, destinationAccountId, amount, reference }: TransferRequest) =>
      api<TransferMoneyResponseDto>(`/accounts/${accountId}/transfer`, {
        method: "POST",
        body: { destinationAccountId, amount, reference },
        idempotencyKey: newIdempotencyKey(),
      }),
    onSuccess,
  });
}

/* --- lifecycle ----------------------------------------------------------- */

type LifecycleAction = "freeze" | "unfreeze" | "close";

/**
 * Freeze, unfreeze or close.
 *
 * One hook for all three because the call shape is identical and only the path
 * segment differs; splitting it would be three copies of the same four lines.
 */
export function useAccountLifecycle() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ accountId, action }: { accountId: string; action: LifecycleAction }) =>
      api<AccountResponseDto>(`/accounts/${accountId}/${action}`, { method: "POST" }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.accounts }),
  });
}

export function useRenameAccount() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ accountId, name }: { accountId: string; name: string }) =>
      api<AccountResponseDto>(`/accounts/${accountId}/rename`, { method: "POST", body: { name } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.accounts }),
  });
}
