/** Keeps push messages going for whoever is signed in, and opens what is tapped. Shows nothing. */
import { useEffect, useEffectEvent, useSyncExternalStore } from 'react';
import { AppState } from 'react-native';
import { useRouter } from 'expo-router';

import { alertKeys } from '@/api/alerts';
import { bookingKeys } from '@/api/bookings';
import { messageKeys, openedMessage } from '@/api/messages';
import { queryClient } from '@/api/queries';
import { useI18n } from '@/i18n/i18n';
import { isTab, nextStep, pushedDestination } from '@/messages/target';
import { useSession } from '@/session/session';

import { library, push, type PushState } from './push';
import { targets } from './targets';

export function usePushState(): PushState {
  return useSyncExternalStore(push.subscribe, push.state);
}

/** Everything a message can be about. Only what is on a screen is read at once, the rest when it is next looked at. */
function readAgain(): void {
  for (const queryKey of [messageKeys.newest, messageKeys.list, alertKeys.all, bookingKeys.bookings, bookingKeys.repeats, ['driver']]) {
    void queryClient.invalidateQueries({ queryKey });
  }
}

export function PushKeeper(): null {
  const { m } = useI18n();
  const { session, canDrive, switchMode } = useSession();
  const userId = session.status === 'signedIn' ? session.user.id : null;

  useEffect(() => void push.channels(m), [m]);

  useEffect(() => {
    if (!userId) return;
    push.open(userId);
    const subscription = AppState.addEventListener('change', (state) => state === 'active' && push.refresh());
    return () => subscription.remove();
  }, [userId]);

  const tapped = useEffectEvent((data: unknown) => {
    const pushed = pushedDestination(data);
    // Signed out: it was for somebody who has left this phone, so it is not kept for the next one either.
    if (!userId || !pushed) return;
    if (pushed.messageId) openedMessage(pushed.messageId);
    targets.open(pushed.to);
  });
  useEffect(() => {
    const lib = library();
    if (!lib) return;
    // Delivery is at least once; the same message is shown only once while the app is open.
    const shown = new Set<unknown>();
    let last: string | undefined;
    lib.setNotificationHandler({
      handleNotification: async ({ request }) => {
        const id = request.content.data?.messageId;
        const again = id !== undefined && shown.has(id);
        shown.add(id);
        return { shouldShowBanner: !again, shouldShowList: !again, shouldPlaySound: !again, shouldSetBadge: false };
      },
    });
    const take = (response: import('expo-notifications').NotificationResponse | null) => {
      if (!response) return;
      lib.clearLastNotificationResponse();
      if (response.actionIdentifier === lib.DEFAULT_ACTION_IDENTIFIER) tapped(response.notification.request.content.data);
    };
    const subscriptions = [
      lib.addNotificationReceivedListener(readAgain),
      lib.addNotificationResponseReceivedListener(take),
      lib.addPushTokenListener(({ data }) => {
        // Also called when we ask for the address ourselves; only another one is news.
        const address = JSON.stringify(data);
        if (address === last) return;
        last = address;
        push.refresh();
      }),
    ];
    // The tap that started the app came before anybody listened.
    take(lib.getLastNotificationResponse());
    return () => subscriptions.forEach((subscription) => subscription.remove());
  }, []);

  // A tapped message can lie on the other side of the app, which has to be there before its screen can open.
  const router = useRouter();
  const wanted = useSyncExternalStore(targets.subscribe, targets.wanted);
  const mode = session.status === 'signedIn' ? session.mode : null;
  const proceed = useEffectEvent(() => {
    if (!wanted || !mode) return;
    const step = nextStep(wanted, mode, canDrive);
    if (step.do === 'switch') {
      // Leave these screens first: switching replaces the tabs underneath.
      router.dismissTo('/');
      switchMode(step.mode);
      return;
    }
    targets.clear();
    if (isTab(step.to)) {
      router.dismissTo(step.to.pathname as '/rides' | '/trips');
      return;
    }
    // Not a second time when it is open already, such as the trip a join request belongs to.
    router.navigate({ pathname: step.to.pathname, params: step.to.params ?? {} } as Parameters<typeof router.navigate>[0]);
  });
  useEffect(() => {
    // After the screens of this side have been mounted.
    const timer = setTimeout(proceed, 0);
    return () => clearTimeout(timer);
  }, [wanted, mode]);
  return null;
}
