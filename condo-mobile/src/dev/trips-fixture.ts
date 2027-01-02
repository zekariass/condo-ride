/**
 * DEVELOPMENT ONLY. Link parameters for the driver's trips, on any `…/--/driving/…` screen. First open
 * `…/--/drive?fixture=approved&then=drive` for an approved driver in driving mode, then for example:
 *
 * - `…/--/driving/publish?trips=<scenario>` with a name from SCENARIOS (trips-answers.ts); `trips=off` ends it.
 * - `pay=<both|online|cash|none>`: how riders can pay at the moment (D03i, D03j).
 * - `lang=am|en`, `clock=ethiopian|international`, `calendar=ethiopian|gregorian`: on this phone only.
 * - `draft=<field:value,…>` prefills the form: route, days (12345), back (17:30), time, seats, skip, date, cash (on); `draft=clear`
 *   forgets it, and what was used last time.
 * - `open=<sheet>` and `press=publish|twice` and `scroll=end` are read by the screens (src/trips/dev-params.ts). `n=<anything>` starts again.
 * - `run=<scenario>` with a name from RUN_SCENARIOS (run-answers.ts) on `…/--/driving/run/run`: a trip of its own that keeps
 *   what is done. `trouble=offline|lost|refuse|unresolved|noCash|none` changes how it answers. `do=<action,…>` does things through
 *   the real checks and queue: qr:Samuel, pin:Samuel, noshow:Hana, cash:Hana, nocash:Hana, off:Hana, arrive:2, depart:2,
 *   ready, start, complete. The run screen reads `open=list|complete|byHand|noShow|scan` and `press=main|accept|decline|pin4821`.
 * - `money=<scenario>` with a name from SCENARIOS (earnings-answers.ts): earnings and commission; `money=off` ends it. Screens:
 *   `…/--/driving/commission`, `…/--/driving/how-to-pay` (`press=copy`), and `tab=earnings` with `open=day|week|month`, or
 *   `open=week-2` for two weeks back. With `run=…` completing the trip adds its commission.
 * - `rewards=<some|many|none|down|off>` on `…/--/driving/rewards` (reward-answers.ts); `money=rewards` has money from rewards to
 *   pay with on `…/--/driving/commission`.
 * - `policies=<terms|both|bare|down|off>`, with `tab=today`: a new version of the terms or the privacy policy.
 * - `tab=today|trips|earnings|account` goes to a tab (`tab=account&open=signout`: the question before signing out). Trip ids of the busy scenario: next, past, cancelled; schedules: first, paused.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useRouter } from 'expo-router';
import Storage from 'expo-sqlite/kv-store';

import { setDevInterceptor } from '@/api/client';
import { earningsKeys } from '@/api/earnings';
import { queryClient } from '@/api/queries';
import { rewardKeys } from '@/api/rewards';
import { useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';
import { tripDraftStore } from '@/storage/trip-draft';
import { checkPin, checkQr } from '@/running/boarding';
import { serverNow } from '@/running/clock';
import { record, runQueue, runSession, runStore } from '@/running/runs';
import { DEFAULT_TIME, nextDate, type TripDraft } from '@/trips/draft';

import { answer } from './driver-fixture';
import { chooseEarnings } from './earnings-answers';
import { choosePolicies } from './policies-answers';
import { chooseDriverRewards } from './reward-answers';
import { answerRun, chooseRun, chooseTrouble, passOf } from './run-answers';
import { choosePay, chooseScenario } from './trips-answers';

function draftFrom(text: string): TripDraft {
  const values = Object.fromEntries(text.split(',').map((pair) => pair.split(/:(.*)/s)));
  const time = values.time ?? DEFAULT_TIME;
  return {
    routeId: values.route ?? null,
    vehicleId: null,
    date: values.date === 'today' ? isoDateInAddis(new Date()) : (values.date ?? nextDate(time, new Date())),
    time,
    days: [...(values.days ?? '')].map(Number),
    seats: values.seats ? Number(values.seats) : null,
    skipped: values.skip ? values.skip.split('+') : [],
    joinOnTheWay: true,
    cash: values.cash === 'on',
    returnTime: values.back ?? null,
  };
}

const RUN = 'run';

/** The running trip, if one was chosen, then everything else. */
const answerAll = async (request: Request) => (await answerRun(request)) ?? answer(request);

/** Waits for the trip to be on the phone, then does each thing as the screens would. */
async function act(list: string): Promise<void> {
  for (let i = 0; i < 40 && !runStore.run(RUN).snapshot; i++) await new Promise((resolve) => setTimeout(resolve, 250));
  const manifest = runStore.run(RUN).snapshot?.manifest;
  if (!manifest) return;
  for (const item of list.split(',')) {
    const [what, whom = ''] = item.split(':');
    const stopSeq = Number(whom);
    const pass = passOf(whom);
    if (what === 'arrive') record(RUN, { type: 'ARRIVED_AT_STOP', stopSeq });
    else if (what === 'depart') record(RUN, { type: 'DEPARTED_STOP', stopSeq });
    else if (what === 'ready' || what === 'start' || what === 'complete') runQueue.command(RUN, what === 'ready' ? 'READY' : what === 'start' ? 'START' : 'COMPLETE');
    else if (pass) {
      const { bookingId } = pass;
      const rider = manifest.passengers.find((p) => p.bookingId === bookingId);
      if (what === 'qr' || what === 'pin') {
        const at = rider?.pickupSeq ?? 1;
        const started = Date.now();
        const check = what === 'qr' ? checkQr(pass.qr, manifest, at, serverNow()) : checkPin(pass.pin, manifest, at);
        console.info(`run fixture: ${what} check ${check.result}, ${Date.now() - started} ms`);
        if (check.result === 'ok') record(RUN, { type: 'BOARDED', bookingId, method: what === 'qr' ? 'QR' : 'PIN', code: what === 'qr' ? pass.qr : pass.pin });
      }
      if (what === 'noshow') record(RUN, { type: 'NO_SHOW', bookingId });
      if (what === 'cash') record(RUN, { type: 'CASH_COLLECTED', bookingId, amountMinor: rider?.payable.amountMinor ?? 0 });
      if (what === 'nocash') record(RUN, { type: 'CASH_NOT_COLLECTED', bookingId });
      if (what === 'off') record(RUN, { type: 'DROPPED_OFF', bookingId });
    }
  }
}

export function TripsFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock, setCalendar } = useI18n();
  const { session, refreshUser } = useSession();
  const router = useRouter();

  const apply = useEffectEvent(() => {
    const { trips, lang, clock, calendar, draft, tab, run, trouble, open, money, rewards, policies } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (draft && session.status === 'signedIn') {
      tripDraftStore.clear();
      Storage.removeItemSync('trips.last.v1');
      if (draft !== 'clear') tripDraftStore.save(session.user.id, { draft: draftFrom(draft), attempt: null });
    }
    if (trips && chooseScenario(trips)) {
      choosePay(params.pay ?? 'both');
      setDevInterceptor(answerAll);
      void queryClient.resetQueries({ queryKey: ['driver'] });
    }
    if (money && chooseEarnings(money)) {
      setDevInterceptor(answerAll);
      void queryClient.resetQueries({ queryKey: earningsKeys.all });
    }
    if (rewards && chooseDriverRewards(rewards)) {
      setDevInterceptor(answerAll);
      void queryClient.resetQueries({ queryKey: rewardKeys.driver });
    }
    if (policies && choosePolicies(policies)) {
      setDevInterceptor(answerAll);
      void refreshUser();
    }
    if (trouble) chooseTrouble(trouble);
    if (run && session.status === 'signedIn' && chooseRun(run)) {
      setDevInterceptor(answerAll);
      // A new trip with the same id: nothing of the last one may be left.
      runSession.clear();
      runSession.open(session.user.id);
      void queryClient.resetQueries({ queryKey: ['driver'] });
    }
    if (params.do) void act(params.do);
    if (tab === 'account') router.dismissTo({ pathname: '/profile', params: open ? { open } : {} });
    else if (tab === 'earnings') router.dismissTo({ pathname: '/earnings', params: { ...(open ? { open } : {}), ...(params.n ? { n: params.n } : {}) } });
    else if (tab) router.dismissTo(tab === 'trips' ? '/trips' : '/today');
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
