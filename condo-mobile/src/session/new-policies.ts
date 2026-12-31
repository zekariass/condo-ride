/** New versions of the terms and the privacy policy, for whoever agreed to an earlier one. */
import type { components } from '@/api/schema';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatDate, type DisplayPrefs } from '@/lib/format';

export type NewPolicy = components['schemas']['NewPolicyView'];
type Me = components['schemas']['MeResponse'];

const put = new Set<string>();
const keyOf = (userId: string, { document, version }: NewPolicy) => `${userId} ${document} ${version}`;

/** What to tell now. A profile kept by an earlier version of the app does not have the list. */
export function policiesToTell(user: Pick<Me, 'id'> & { newPolicies?: NewPolicy[] }): NewPolicy[] {
  return (user.newPolicies ?? []).filter((policy) => !put.has(keyOf(user.id, policy)));
}

/** Not again until the app starts the next time; for good once the server knows that they have been seen. */
export function putAway(userId: string, policies: NewPolicy[]): void {
  policies.forEach((policy) => put.add(keyOf(userId, policy)));
}

export function policiesTitle(policies: NewPolicy[], m: Messages): string {
  const [first, second] = policies;
  if (second) return m.newPolicies.both;
  return first?.document === 'PRIVACY' ? m.newPolicies.privacy : m.newPolicies.terms;
}

/** "From Mon 1 March 2027". */
export function fromText({ from }: NewPolicy, m: Messages, prefs: DisplayPrefs): string | null {
  return from ? interpolate(m.newPolicies.from, { date: formatDate(`${from}T09:00:00Z`, prefs) }) : null;
}
