/** What the driver earned, what is owed in commission and how it changed (API specification §3.9). */
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';

import { api, unwrap } from './client';
import type { EarningsPeriod } from './earnings-types';
import { queryClient } from './queries';

const PAGE = 20;

const page = (cursor?: string) => ({ limit: PAGE, ...(cursor ? { cursor } : {}) });

export const earningsApi = {
  wallet: () => unwrap(api.GET('/v1/driver/wallet')),
  unpaid: (cursor?: string) => unwrap(api.GET('/v1/driver/liabilities', { params: { query: { status: 'OPEN', ...page(cursor) } } })),
  transactions: (cursor?: string) => unwrap(api.GET('/v1/driver/wallet/transactions', { params: { query: page(cursor) } })),
  /** As much of the commission as the rewards cover, oldest trip first. */
  payFromEarnings: (key: string) => unwrap(api.POST('/v1/driver/wallet/pay-from-earnings', { params: { header: { 'Idempotency-Key': key } } })),
  /** Without a date: the period of now, by the server's clock. */
  earnings: (period: EarningsPeriod, date: string | null) =>
    unwrap(api.GET('/v1/driver/earnings', { params: { query: { period, ...(date ? { date } : {}) } } })),
};

export const earningsKeys = {
  all: ['driver', 'money'] as const,
  wallet: ['driver', 'money', 'wallet'] as const,
  unpaid: ['driver', 'money', 'unpaid'] as const,
  transactions: ['driver', 'money', 'transactions'] as const,
  /** `day`: the first day of the period, so that "now" becomes another period when the day changes. */
  earnings: (period: EarningsPeriod, day: string) => ['driver', 'money', 'earnings', period, day] as const,
};

const STALE = 15_000;

export function useWallet() {
  return useQuery({ queryKey: earningsKeys.wallet, queryFn: earningsApi.wallet, staleTime: STALE });
}

export function useEarnings(period: EarningsPeriod, from: string, date: string | null) {
  return useQuery({ queryKey: earningsKeys.earnings(period, from), queryFn: () => earningsApi.earnings(period, date), staleTime: STALE });
}

export function useUnpaidTrips() {
  return useInfiniteQuery({
    queryKey: earningsKeys.unpaid,
    queryFn: ({ pageParam }) => earningsApi.unpaid(pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    staleTime: STALE,
  });
}

export function useTransactions() {
  return useInfiniteQuery({
    queryKey: earningsKeys.transactions,
    queryFn: ({ pageParam }) => earningsApi.transactions(pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    staleTime: STALE,
  });
}

/** A trip was completed, or the server spoke of the limit: everything about money is read again. */
export function moneyChanged(): void {
  void queryClient.invalidateQueries({ queryKey: earningsKeys.all });
}
