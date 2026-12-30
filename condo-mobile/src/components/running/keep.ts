import { Alert } from 'react-native';

import { useI18n } from '@/i18n/i18n';

/** Runs an action that is written to the phone first, and says so when that fails: nothing is shown as done then. */
export function useKeep(): (action: () => void) => void {
  const { m } = useI18n();
  return (action) => {
    try {
      action();
    } catch {
      Alert.alert(m.run.notKept);
    }
  };
}
