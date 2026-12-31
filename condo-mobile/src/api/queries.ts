import { focusManager, QueryClient, useQuery } from '@tanstack/react-query';
import { AppState } from 'react-native';

import { api, ApiError, unwrap } from './client';
import type { components } from './schema';

export type AppConfig = components['schemas']['AppConfig'];

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 60_000,
      // Do not hammer the server on client errors; retry transient failures twice.
      retry: (failureCount, error) =>
        !(error instanceof ApiError && error.problem.status < 500) && failureCount < 2,
      // Only what says so itself.
      refetchOnWindowFocus: false,
    },
  },
});

// While a driver's trip runs, the app goes on in the background. Nobody looks at it there: nothing is asked regularly.
AppState.addEventListener('change', (state) => focusManager.setFocused(state !== 'background'));

export const queryKeys = {
  appConfig: ['app-config'] as const,
};

/** GET /v1/app-config: versions, visible feature flags, emergency numbers. Public. */
export function useAppConfig() {
  return useQuery({
    queryKey: queryKeys.appConfig,
    queryFn: () => unwrap(api.GET('/v1/app-config')),
    staleTime: 5 * 60_000,
  });
}
