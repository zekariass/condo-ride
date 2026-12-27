import { File, Paths } from 'expo-file-system';
import { shareAsync } from 'expo-sharing';
import Storage from 'expo-sqlite/kv-store';
import { Platform } from 'react-native';

import { en } from '@/i18n/en';
import { closedAccount } from '@/storage/closed-account';

import { clearCopies, shareCopy } from '../copy';
import { waysToFinish } from '../open-business';

jest.mock('expo-sqlite/kv-store', () => {
  const kept = new Map<string, string>();
  return { __esModule: true, default: { getItemSync: (k: string) => kept.get(k) ?? null, setItemSync: (k: string, v: string) => kept.set(k, v), removeItemSync: (k: string) => kept.delete(k) } };
});
jest.mock('expo-sharing', () => ({ shareAsync: jest.fn() }));
/** Just enough of a file system: what exists, by path. */
jest.mock('expo-file-system', () => {
  const files = new Map<string, string>();
  const join = (parts: (string | { uri: string })[]) => parts.map((part) => (typeof part === 'string' ? part : part.uri)).join('/');
  class Directory {
    uri: string;
    constructor(...parts: (string | { uri: string })[]) {
      this.uri = join(parts);
    }
    get exists() {
      return files.has(this.uri);
    }
    create() {
      files.set(this.uri, '');
    }
    delete() {
      [...files.keys()].filter((path) => path.startsWith(this.uri)).forEach((path) => files.delete(path));
    }
  }
  class File extends Directory {
    write(text: string) {
      files.set(this.uri, text);
    }
    textSync() {
      return files.get(this.uri);
    }
  }
  return { Directory, File, Paths: { cache: 'file:/cache' } };
});

const share = jest.mocked(shareAsync);
const os = Platform.OS;
const lastCopy = () => new File(share.mock.lastCall![0]);

beforeEach(() => {
  share.mockReset();
  clearCopies();
});
afterEach(() => {
  Platform.OS = os;
});

describe('the copy', () => {
  it('is a page that exists while it is shared, and is gone afterwards', async () => {
    Platform.OS = 'ios';
    let seen: string | undefined;
    share.mockImplementation(async (uri) => {
      seen = new File(uri).textSync();
    });
    await shareCopy('<p>ሰላም</p>', 'A copy');
    expect(seen).toBe('<p>ሰላም</p>');
    expect(lastCopy().uri).toMatch(new RegExp(`^${String(Paths.cache)}/my-data/condo-ride-\\d{4}-\\d\\d-\\d\\d\\.html$`));
    expect(lastCopy().exists).toBe(false);
  });

  it('stays on Android for the app that was chosen, until it is cleared', async () => {
    Platform.OS = 'android';
    await shareCopy('<p>1</p>', 'A copy');
    expect(lastCopy().exists).toBe(true);
    clearCopies();
    expect(lastCopy().exists).toBe(false);
  });

  it('does not stay when sharing fails', async () => {
    Platform.OS = 'android';
    share.mockRejectedValue(new Error('no app'));
    await expect(shareCopy('<p>1</p>', 'A copy')).rejects.toThrow('no app');
    expect(lastCopy().exists).toBe(false);
  });
});

describe('a deleted account', () => {
  const now = new Date('2026-12-27T08:00:00Z');

  it('is remembered until its date', () => {
    expect(closedAccount.eraseAfter(now)).toBeNull();
    closedAccount.remember('2027-01-10T08:00:00Z');
    expect(closedAccount.eraseAfter(now)).toBe('2027-01-10T08:00:00Z');
    expect(closedAccount.eraseAfter(new Date('2027-01-10T08:00:00Z'))).toBeNull();
    // It does not come back when the phone's clock is set back.
    expect(closedAccount.eraseAfter(now)).toBeNull();
  });

  it('is forgotten after signing in, and unreadable text is nothing', () => {
    closedAccount.remember('2027-01-10T08:00:00Z');
    closedAccount.forget();
    expect(closedAccount.eraseAfter(now)).toBeNull();
    Storage.setItemSync('account.closed.v1', 'soon');
    expect(closedAccount.eraseAfter(now)).toBeNull();
  });
});

it('knows where everything that is open can be finished', () => {
  const ways = waysToFinish(Object.keys(en.myData.open));
  expect(ways.map(({ code }) => code)).toEqual(Object.keys(en.myData.open));
  expect(ways.find(({ code }) => code === 'COMMISSION_OWED')?.to).toEqual({ side: 'driver', pathname: '/driving/commission' });
  expect(waysToFinish(['SOMETHING_NEW', 'constructor', 'BOOKED_RIDES']).map(({ code }) => code)).toEqual(['BOOKED_RIDES']);
});
