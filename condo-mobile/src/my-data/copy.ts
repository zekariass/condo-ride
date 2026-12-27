/**
 * Handing over the copy of a person's data. It says where they live and go, so it stays in the app's cache only as long as
 * another app may still be reading it. Nothing here is logged.
 */
import { Directory, File, Paths } from 'expo-file-system';
import { shareAsync } from 'expo-sharing';
import { Platform } from 'react-native';

import { isoDateInAddis } from '@/lib/format';

const folder = () => new Directory(Paths.cache, 'my-data');

/** Removes every copy this phone still has. */
export function clearCopies(): void {
  try {
    const copies = folder();
    if (copies.exists) copies.delete();
  } catch {
    // The system clears the cache directory itself.
  }
}

/** Opens the phone's share sheet: save it, print it or send it. Throws when it cannot be written or shared. */
export async function shareCopy(html: string, title: string): Promise<void> {
  clearCopies();
  const copies = folder();
  copies.create({ intermediates: true, idempotent: true });
  const file = new File(copies, `condo-ride-${isoDateInAddis(new Date())}.html`);
  try {
    file.create({ overwrite: true });
    file.write(html);
    await shareAsync(file.uri, { mimeType: 'text/html', UTI: 'public.html', dialogTitle: title });
  } catch (error) {
    clearCopies();
    throw error;
  }
  // Android says "done" when an app has been chosen, which may read the file later: there it goes when this screen
  // opens again, at the next copy, or at sign-out.
  if (Platform.OS === 'ios') clearCopies();
}
