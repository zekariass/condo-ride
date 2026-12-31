import { useEffect, useState } from 'react';
import { useIsFocused, useLocalSearchParams, useRouter } from 'expo-router';
import { StatusBar } from 'expo-status-bar';

import { Notice } from '@/components/driver/parts';
import { Button } from '@/components/ui';
import { WelcomeScreen } from '@/components/welcome-screen';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate } from '@/lib/format';
import { driveIntent } from '@/session/drive-intent';
import { closedAccount } from '@/storage/closed-account';

/**
 * P01 Welcome (Figma node 21:2): brand, language switch, value proposition, get started / drive.
 * After deleting the account, until when it can still be kept (Figma 117:215).
 * Both actions start phone sign-in; "I want to drive" then opens the driver application.
 */
export default function Welcome() {
  const { m, language, calendar, setLanguage } = useI18n();
  const router = useRouter();
  const focused = useIsFocused();
  const { lang } = useLocalSearchParams<{ lang?: string }>();

  // Read once: this screen opens after every sign-out.
  const [deletedAfter] = useState(() => closedAccount.eraseAfter(new Date()));

  const start = (drive: boolean) => {
    driveIntent.set(drive);
    router.push('/phone');
  };

  // Development builds only: `…/--/welcome?lang=am|en` sets the language (simulator checks without tapping).
  // Signing in: `…/--/phone?phone=…`.
  useEffect(() => {
    if (!__DEV__) return;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
  }, [lang, setLanguage]);

  return (
    <WelcomeScreen title={m.welcome.title} body={m.welcome.subtitle}>
      {focused ? <StatusBar style="light" /> : null}
      {deletedAfter ? (
        <Notice
          tone="warning"
          title={interpolate(m.myData.closedTitle, { date: formatDate(deletedAfter, { language, calendar }) })}
          body={m.myData.closedBody}
        />
      ) : null}
      <Button label={m.welcome.getStarted} onPress={() => start(false)} />
      <Button label={m.welcome.drive} variant="outlineOnTeal" icon="car" onPress={() => start(true)} />
    </WelcomeScreen>
  );
}
