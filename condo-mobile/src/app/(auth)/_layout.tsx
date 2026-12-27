import { Stack } from 'expo-router';

// Without it the first screen by name opens after signing out: the phone number, not the welcome.
export const unstable_settings = { anchor: 'welcome' };

/** Signed-out screens: P01 welcome, P02 sign in (phone, then code). */
export default function AuthLayout() {
  return <Stack screenOptions={{ headerShown: false }} />;
}
