/** Rewards for drivers (API specification §2.5) and ride credit for passengers (§2.4). */
import { useQuery } from '@tanstack/react-query';

import { useSession } from '@/session/session';

import { api, unwrap } from './client';
import { queryClient } from './queries';
import type { components } from './schema';

type Schemas = components['schemas'];

/** `freeJourneys`: those that end first are used first. A programme is listed twice while its last reward still waits for budget. */
export type DriverRewards = Schemas['DriverRewards'];
export type FreeJourneys = Schemas['FreeJourneys'];
export type RewardGoal = Schemas['DriverRewardGoal'];
export type DriverAward = Schemas['DriverAward'];

/** `usable` is false until rides can be paid in the app. `invitation` is absent while no campaign runs. */
export type RideCredit = Schemas['RideCredit'];
export type CashbackOffer = Schemas['CashbackOffer'];
export type Invitation = Schemas['Invitation'];
export type EnteredCode = Schemas['EnteredInvitationCode'];
export type CreditEntry = Schemas['RideCreditEntry'];

const STALE = 15_000;

export const rewardsApi = {
  driver: () => unwrap(api.GET('/v1/driver/rewards')),
  credit: () => unwrap(api.GET('/v1/wallet')),
  enterCode: (code: string) => unwrap(api.POST('/v1/referrals', { body: { code } })),
};

export const rewardKeys = {
  /** Under the driver's money: what changes that changes this. */
  driver: ['driver', 'money', 'rewards'] as const,
  credit: ['ride-credit'] as const,
};

export function useDriverRewards() {
  return useQuery({ queryKey: rewardKeys.driver, queryFn: rewardsApi.driver, staleTime: STALE });
}

export function useRideCredit() {
  const signedIn = useSession().session.status === 'signedIn';
  return useQuery({ queryKey: rewardKeys.credit, queryFn: rewardsApi.credit, enabled: signedIn, staleTime: STALE });
}

export async function enterCode(code: string): Promise<void> {
  queryClient.setQueryData(rewardKeys.credit, await rewardsApi.enterCode(code));
}
