import { Stack } from 'expo-router';

// Development builds only: `…/--/drive?fixture=<name>` answers the driver endpoints from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const DriverFixture: React.ComponentType | null = __DEV__ ? require('@/dev/driver-fixture').DriverFixture : null;

/** Driver application (D08–D12) and its status (D01), reachable by anyone signed in. */
export default function DriveLayout() {
  return (
    <>
      {DriverFixture ? <DriverFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}

/** A step opened directly still has the overview underneath. */
export const unstable_settings = { anchor: 'index' };
