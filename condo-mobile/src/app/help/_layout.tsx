import { Stack } from 'expo-router';

// Development builds only: `…/--/help?support=<name>` answers requests for help from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const SupportFixture: React.ComponentType | null = __DEV__ ? require('@/dev/support-fixture').SupportFixture : null;

/** Asking for help and reporting something, for riding and driving alike. */
export default function HelpLayout() {
  return (
    <>
      {SupportFixture ? <SupportFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
