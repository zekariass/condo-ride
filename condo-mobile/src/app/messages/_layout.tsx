import { Stack } from 'expo-router';

// Development builds only: `…/--/messages?alerts=<name>` answers messages and route alerts from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const MessagesFixture: React.ComponentType | null = __DEV__ ? require('@/dev/messages-fixture').MessagesFixture : null;

/** The inbox and its settings, for riding and driving alike. */
export default function MessagesLayout() {
  return (
    <>
      {MessagesFixture ? <MessagesFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
