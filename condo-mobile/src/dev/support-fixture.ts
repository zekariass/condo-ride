/**
 * DEVELOPMENT ONLY. Link parameters for Help, signed in, in both modes:
 *
 * - `support=<scenario>` with a name from SCENARIOS (support-answers.ts); `support=off` goes back to the server.
 * - `lang=am|en`, `clock=ethiopian|international`: on this phone only. `n=<anything>` starts again.
 * - `…/--/help?support=some`; `…/--/help?support=some&booking=<id>` or `&ride=<id>` as from that trip (their fixtures first).
 * - `…/--/help/new?topic=UNSAFE_DRIVING&support=some`, with `press=send` to send the example.
 * - `…/--/help/answered?support=some` (also `waiting`, `closed`, `over`, `gone`), with `press=send`.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams } from 'expo-router';

import { setDevInterceptor } from '@/api/client';
import { queryClient } from '@/api/queries';
import { supportKeys } from '@/api/support';
import { useI18n } from '@/i18n/i18n';

import { answer } from './driver-fixture';
import { answerPassenger } from './repeat-answers';
import { answerRun } from './run-answers';
import { chooseSupport } from './support-answers';

/** Whatever has been chosen on any of the fixtures' screens stays. */
const answerAll = async (request: Request) => (await answerPassenger(request)) ?? (await answerRun(request)) ?? answer(request);

export function SupportFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock } = useI18n();
  const apply = useEffectEvent(() => {
    const { support, lang, clock } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (support && chooseSupport(support)) {
      setDevInterceptor(answerAll);
      void queryClient.resetQueries({ queryKey: supportKeys.all });
    }
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
