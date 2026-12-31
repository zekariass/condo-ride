import { QueryClientProvider } from '@tanstack/react-query';
import { useFonts } from 'expo-font';
import { Stack, useRouter } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useEffect } from 'react';
import { GestureHandlerRootView } from 'react-native-gesture-handler';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { queryClient } from '@/api/queries';
import { UpdateApp } from '@/components/update-app';
import { I18nProvider } from '@/i18n/i18n';
import { PushKeeper } from '@/push/keeper';
import { RunKeeper } from '@/running/hooks';
import { driveIntent } from '@/session/drive-intent';
import { SessionProvider, useSession } from '@/session/session';
import { useNeedsApp, useTooOld } from '@/session/too-old';
import { APP_FONTS } from '@/theme/fonts';

SplashScreen.preventAutoHideAsync();

export default function RootLayout() {
  const [fontsLoaded, fontError] = useFonts(APP_FONTS);

  // Without fonts the system font is used; never block the app on a font failure.
  if (!fontsLoaded && !fontError) return null;

  return (
    <GestureHandlerRootView style={{ flex: 1 }}>
      <SafeAreaProvider>
        <QueryClientProvider client={queryClient}>
          <I18nProvider>
            <SessionProvider>
              <CurrentApp />
            </SessionProvider>
          </I18nProvider>
        </QueryClientProvider>
      </SafeAreaProvider>
    </GestureHandlerRootView>
  );
}

/** The app, unless this version is too old for the server and nobody is on a trip with it. */
function CurrentApp() {
  return useTooOld() ? <OldApp /> : <RootNavigator />;
}

function OldApp() {
  const { session } = useSession();
  const needed = useNeedsApp();
  const ready = session.status !== 'restoring' && needed !== null;
  useEffect(() => {
    if (ready) SplashScreen.hideAsync();
  }, [ready]);
  if (!ready) return null;
  return needed ? <RootNavigator /> : <UpdateApp />;
}

/**
 * One route group per audience (technical design §17). Guards decide which group exists; the server still
 * authorises every request.
 */
function RootNavigator() {
  const { session, canDrive } = useSession();
  const router = useRouter();
  const restoring = session.status === 'restoring';
  const signedIn = session.status === 'signedIn';
  const driving = signedIn && session.mode === 'driver' && canDrive;

  // The splash stays up while the stored session is restored, so a signed-in person never sees the welcome screen flash.
  useEffect(() => {
    if (!restoring) SplashScreen.hideAsync();
  }, [restoring]);

  // "I want to drive" on the welcome screen opens the application (or its status) once signed in.
  useEffect(() => {
    if (signedIn && driveIntent.take()) router.push('/drive');
  }, [signedIn, router]);

  if (restoring) return null;

  return (
    <>
      <StatusBar style="auto" />
      {/* In both modes: a trip that is running stays shared while its driver looks at something else in the app. */}
      {signedIn && canDrive ? <RunKeeper /> : null}
      <PushKeeper />
      <Stack screenOptions={{ headerShown: false }}>
        <Stack.Protected guard={!signedIn}>
          <Stack.Screen name="(auth)" />
        </Stack.Protected>
        <Stack.Protected guard={signedIn && !driving}>
          <Stack.Screen name="(passenger)" />
          <Stack.Screen name="riding" />
        </Stack.Protected>
        <Stack.Protected guard={driving}>
          <Stack.Screen name="(driver)" />
          <Stack.Screen name="driving" />
        </Stack.Protected>
        <Stack.Protected guard={signedIn}>
          <Stack.Screen name="drive" />
          <Stack.Screen name="messages" />
          <Stack.Screen name="safety" />
          <Stack.Screen name="help" />
          <Stack.Screen name="chat" />
          <Stack.Screen name="my-data" />
        </Stack.Protected>
      </Stack>
    </>
  );
}
