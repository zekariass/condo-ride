/**
 * DEVELOPMENT ONLY. A new version of the terms or the privacy policy that this person has not seen (P22). Reached only
 * through src/dev, so it is not in production bundles.
 */
import type { Me } from '@/session/session';
import { tokenStore } from '@/session/token-store';
import type { NewPolicy } from '@/session/new-policies';

const SCENARIOS = ['terms', 'both', /** Nothing was written about it. */ 'bare', /** OK cannot be saved. */ 'down'] as const;
type Scenario = (typeof SCENARIOS)[number];

let scenario: Scenario | null = null;
let version = '';
let agreed = false;

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });

function newPolicies(): NewPolicy[] {
  if (agreed) return [];
  if (scenario === 'bare') return [{ document: 'PRIVACY', version }];
  const terms: NewPolicy = {
    document: 'TERMS',
    version,
    from: '2027-03-01',
    changeEn: 'You can cancel free of charge until 30 minutes before departure, instead of 60.',
    changeAm: 'ከመነሻው 30 ደቂቃ በፊት ድረስ ያለ ክፍያ መሰረዝ ይችላሉ፤ ከዚህ በፊት 60 ነበር።',
  };
  const privacy: NewPolicy = {
    document: 'PRIVACY',
    version,
    from: '2027-03-01',
    changeEn: 'We keep the messages of a trip for 60 days instead of 90.',
    changeAm: 'የጉዞ መልዕክቶችን ለ90 ቀናት ሳይሆን ለ60 ቀናት እናስቀምጣለን።',
  };
  return scenario === 'both' ? [terms, privacy] : [terms];
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerPolicies(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname } = new URL(request.url);
  if (pathname === '/v1/me/consents') {
    await new Promise((resolve) => setTimeout(resolve, 400));
    if (scenario === 'down') throw new TypeError('Network request failed');
    agreed = true;
    return new Response(null, { status: 204 });
  }
  if (pathname !== '/v1/me' || request.method !== 'GET') return null;
  const me = await tokenStore.getProfile<Me>();
  return me && json({ ...me, newPolicies: newPolicies() });
}

export function choosePolicies(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) scenario = name as Scenario;
  else return false;
  agreed = false;
  // Put away once does not mean put away the next time it is chosen.
  version = `sample-${Date.now()}`;
  return true;
}
