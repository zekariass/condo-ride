/** Driver application, documents and vehicles (API specification §2.5). */
import { useQuery } from '@tanstack/react-query';

import { api, ApiError, unwrap } from './client';
import type { DriverProfile, DriverProfilePatch, NewDocument, NewVehicle, VehiclePatch } from './driver-types';
import { queryClient } from './queries';

export const driverApi = {
  operatorTypes: () => unwrap(api.GET('/v1/driver/operator-types')),

  /** Null when the person has never applied. */
  async profile(): Promise<DriverProfile | null> {
    try {
      return await unwrap(api.GET('/v1/driver/profile'));
    } catch (error) {
      if (error instanceof ApiError && error.problem.status === 404) return null;
      throw error;
    }
  },

  apply: (operatorType: string) => unwrap(api.POST('/v1/driver/application', { body: { operatorType } })),
  updateProfile: (body: DriverProfilePatch) => unwrap(api.PATCH('/v1/driver/profile', { body })),
  submitApplication: () => unwrap(api.POST('/v1/driver/application/submit')),

  createDocument: (body: NewDocument) => unwrap(api.POST('/v1/driver/documents', { body })),
  submitDocument: (id: string) => unwrap(api.POST('/v1/driver/documents/{id}/submit', { params: { path: { id } } })),

  addVehicle: (body: NewVehicle) => unwrap(api.POST('/v1/driver/vehicles', { body })),
  updateVehicle: (id: string, body: VehiclePatch) =>
    unwrap(api.PATCH('/v1/driver/vehicles/{id}', { params: { path: { id } }, body })),
};

export const driverKeys = {
  profile: ['driver', 'profile'] as const,
  operatorTypes: ['driver', 'operator-types'] as const,
  vehicleCategories: ['vehicle-categories'] as const,
};

export function useDriverProfile() {
  return useQuery({ queryKey: driverKeys.profile, queryFn: driverApi.profile, staleTime: 10_000 });
}

export function useOperatorTypes() {
  return useQuery({ queryKey: driverKeys.operatorTypes, queryFn: driverApi.operatorTypes, staleTime: 5 * 60_000 });
}

export function useVehicleCategories() {
  return useQuery({
    queryKey: driverKeys.vehicleCategories,
    queryFn: () => unwrap(api.GET('/v1/vehicle-categories')),
    staleTime: 5 * 60_000,
  });
}

/** The server's answer to a change replaces the cached profile. */
export function keepDriverProfile(profile: DriverProfile): DriverProfile {
  queryClient.setQueryData(driverKeys.profile, profile);
  return profile;
}

/** Reads the profile again after a change whose answer is not the profile (documents, vehicles). */
export async function reloadDriverProfile(): Promise<DriverProfile | null> {
  return queryClient.fetchQuery({ queryKey: driverKeys.profile, queryFn: driverApi.profile, staleTime: 0 });
}
