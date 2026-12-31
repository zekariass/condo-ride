/**
 * DEVELOPMENT ONLY. Link parameters for calls and chat, signed in, in both modes:
 *
 * - `chat=<scenario>` with a name from SCENARIOS (contact-answers.ts); `chat=off` goes back to the server.
 * - `lang=am|en`, `clock=ethiopian|international` on `…/--/chat/…`: on this phone only. `n=<anything>` starts again.
 * - As a passenger: `…/--/chat/any?chat=some`, with `press=send`; `…/--/chat/gone?chat=some`; and with the bookings of
 *   riding-fixture.ts `…/--/riding/booking/<next|coming|aboard|arrived>?rides=<busy|road>&chat=<some|early>`.
 * - As a driver, with a trip of run-answers.ts: `…/--/driving/run/run?trips=busy&run=<ahead|driving|boarding>&chat=some`, then
 *   `…/--/driving/chats/run?chat=some`.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useSegments } from 'expo-router';

import { setDevInterceptor } from '@/api/client';
import { contactKeys } from '@/api/contacts';
import { queryClient } from '@/api/queries';
import { useI18n } from '@/i18n/i18n';

import { chooseContacts } from './contact-answers';
import { answer } from './driver-fixture';
import { answerPassenger } from './repeat-answers';
import { answerRun } from './run-answers';

/** Whatever has been chosen on any of the fixtures' screens stays. */
const answerAll = async (request: Request) => (await answerPassenger(request)) ?? (await answerRun(request)) ?? answer(request);

export function ContactFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock } = useI18n();
  // The other fixtures' screens read these themselves.
  const own = useSegments()[0] === 'chat';
  const apply = useEffectEvent(() => {
    const { chat, lang, clock } = params;
    if (own && (lang === 'am' || lang === 'en')) setLanguage(lang);
    if (own && (clock === 'ethiopian' || clock === 'international')) setClock(clock);
    if (chat && chooseContacts(chat)) {
      setDevInterceptor(answerAll);
      void queryClient.resetQueries({ queryKey: contactKeys.all });
    }
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
