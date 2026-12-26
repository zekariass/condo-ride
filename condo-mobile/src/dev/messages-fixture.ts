/**
 * DEVELOPMENT ONLY. Link parameters for messages and route alerts, on `…/--/messages` and `…/--/messages/settings`, signed
 * in, in both modes:
 *
 * - `alerts=<scenario>`: some, none, failed (changes are refused), lost (the first answer), changed (on another phone), down
 *   (offline; keeps what is on the screen); `alerts=off` goes back to the server. Alerts: work, home, weekend.
 * - `lang=am|en`, `clock=ethiopian|international`, `calendar=ethiopian|gregorian`: on this phone only. The texts of the messages
 *   are in the language of the link that chose the scenario.
 * - `tab=alerts|account|home` (riding) or `tab=today|profile` (driving) goes to a tab.
 * - `phone=on|off|blocked|unavailable` pretends that this phone may or may not receive messages; `phone=real` ends it.
 * - `tap=<number>` opens a message as a tap on it would (0 is the newest: 0 a ride, 1 a request to join, 2 a trip, 3 the rides of
 *   an alert, 4 a booking, 5 the commission, 6 a cancelled booking, 7 the application, 8 a booking that is gone, 9 nothing known,
 *   10 a repeating booking, 11 one that is paused, 12 tomorrow's ride, 13 several rides tomorrow, 14 several trips tomorrow; 10 to 12
 *   need `…/--/riding/ride/tomorrow?repeats=some` first, repeat-answers.ts).
 *   `pushed=<number>` does it as a tapped push. `n=<anything>` starts again. Trips need theirs first, in driving mode:
 *   `…/--/driving/publish?trips=busy` for 2 and `…/--/driving/run/run?run=<scenario>` for 1 (trips-fixture.ts).
 *
 * Then, once a scenario is chosen, the alert form: `…/--/riding/alert`, with `id=work`, or `search=…` as the results have it, and
 * `open=from|start|end|delete`; and the rides of an alert: `…/--/riding/alert-rides?id=work` (`id=gone`, `day=2026-12-01`).
 * Smart search has reasons and trade-offs in the riding scenarios (riding-fixture.ts); `rides=none` has no rides.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useRouter } from 'expo-router';

import { alertKeys } from '@/api/alerts';
import { setDevInterceptor } from '@/api/client';
import type { MessagePage } from '@/api/message-types';
import { messageApi, messageKeys } from '@/api/messages';
import { queryClient } from '@/api/queries';
import { useI18n } from '@/i18n/i18n';
import { destinationOf, pushedDestination } from '@/messages/target';
import { push, type PushState } from '@/push/push';
import { targets } from '@/push/targets';

import { answer } from './driver-fixture';
import { chooseMessages } from './messages-answers';
import { answerPassenger } from './repeat-answers';
import { answerRun } from './run-answers';

const STATES: readonly string[] = ['on', 'off', 'blocked', 'unavailable'] satisfies PushState[];
const TABS: Record<string, '/' | '/alerts' | '/account' | '/today' | '/profile'> = { home: '/', alerts: '/alerts', account: '/account', today: '/today', profile: '/profile' };

/** Whatever has been chosen on any of the fixtures' screens stays. */
const answerAll = async (request: Request) => (await answerPassenger(request)) ?? (await answerRun(request)) ?? answer(request);

export function MessagesFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { language, setLanguage, setClock, setCalendar } = useI18n();
  const router = useRouter();

  const apply = useEffectEvent(async () => {
    const { alerts, lang, clock, calendar, tab, phone, tap, pushed } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (phone === 'real') push.pretend(null);
    else if (phone && STATES.includes(phone)) push.pretend(phone as PushState);
    if (alerts && chooseMessages(alerts, lang === 'am' || lang === 'en' ? lang : language)) {
      setDevInterceptor(answerAll);
      const read = alerts === 'down' ? queryClient.invalidateQueries.bind(queryClient) : queryClient.resetQueries.bind(queryClient);
      void read({ queryKey: alertKeys.all });
      void read({ queryKey: messageKeys.all });
    }
    if (tab && TABS[tab]) router.dismissTo(TABS[tab]);
    const which = tap ?? pushed;
    if (which === undefined) return;
    const { items }: MessagePage = await messageApi.page(20);
    const message = items[Number(which)];
    if (!message) return;
    const to = pushed !== undefined ? pushedDestination({ type: message.type, messageId: message.id, target: message.target })?.to : destinationOf(message.target, message.type);
    console.info(`messages fixture: ${message.type} leads to ${to ? to.pathname : 'nothing'}`);
    if (to) targets.open(to);
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    void apply();
  }, [link]);
  return null;
}
