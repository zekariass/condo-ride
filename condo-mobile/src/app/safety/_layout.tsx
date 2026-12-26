import { Stack } from 'expo-router';

// Development builds only: `…/--/safety/…?safety=<name>` answers contacts, links and calls for help from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const SafetyFixture: React.ComponentType | null = __DEV__ ? require('@/dev/safety-fixture').SafetyFixture : null;

/** Emergency and trusted contacts, for riding and driving alike. */
export default function SafetyLayout() {
  return (
    <>
      {SafetyFixture ? <SafetyFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
