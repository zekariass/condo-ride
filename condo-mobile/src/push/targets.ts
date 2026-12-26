/** Where a tapped message leads, until the app has got there (in memory: a tap only matters right now). */
import type { Destination } from '@/messages/target';

let wanted: Destination | null = null;
const listeners = new Set<() => void>();

function set(next: Destination | null): void {
  wanted = next;
  listeners.forEach((listener) => listener());
}

export const targets = {
  wanted: () => wanted,
  open: (to: Destination) => set(to),
  clear: () => set(null),
  subscribe(listener: () => void): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
};
