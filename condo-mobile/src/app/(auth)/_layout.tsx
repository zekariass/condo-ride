import { Stack } from 'expo-router';

/** Signed-out screens: P01 welcome, P02 sign in (phone, then code). */
export default function AuthLayout() {
  return <Stack screenOptions={{ headerShown: false }} />;
}
