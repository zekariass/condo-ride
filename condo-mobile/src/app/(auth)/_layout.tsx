import { Stack } from 'expo-router';

/** Signed-out screens: welcome now; phone number and OTP (P02) in M1. */
export default function AuthLayout() {
  return <Stack screenOptions={{ headerShown: false }} />;
}
