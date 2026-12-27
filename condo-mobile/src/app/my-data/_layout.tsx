import { Stack } from 'expo-router';

// Development builds only: `…/--/my-data?data=<name>` answers these screens from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const MyDataFixture: React.ComponentType | null = __DEV__ ? require('@/dev/my-data-fixture').MyDataFixture : null;

/** What Condo Ride knows about a person, for riding and driving alike. */
export default function MyDataLayout() {
  return (
    <>
      {MyDataFixture ? <MyDataFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
