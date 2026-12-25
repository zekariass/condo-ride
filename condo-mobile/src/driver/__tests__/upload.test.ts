import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { UploadTicket } from '@/api/driver-types';

import { putFile } from '../files';
import { DocumentUpload, StorageError, type UploadPorts } from '../upload';

const mockUpload = jest.fn();
jest.mock('expo-file-system', () => ({
  File: class {
    uri: string;
    constructor(uri: string) {
      this.uri = uri;
    }
    upload(...args: unknown[]) {
      return mockUpload(this.uri, ...args);
    }
  },
  UploadType: { BINARY_CONTENT: 0 },
}));

const file = { uri: 'file:///cache/a.jpg', contentType: 'image/jpeg' as const, sizeBytes: 1234 };
const details = { type: 'DRIVING_LICENCE' as const, documentNumber: 'AA-1', expiresOn: '2030-01-22' };
const ticket = (n: number): UploadTicket => ({
  documentId: `doc-${n}`,
  upload: { method: 'PUT', url: `https://storage/${n}?signature=x`, headers: { 'Content-Type': 'image/jpeg' }, expiresAt: '2030-01-01T00:00:00Z' },
});
const submitted = { id: 'doc-1', status: 'PENDING' as const };

let ports: { [K in keyof UploadPorts]: jest.Mock };
let progress: number[];
const report = (fraction: number) => progress.push(fraction);

beforeEach(() => {
  let issued = 0;
  progress = [];
  mockUpload.mockReset();
  ports = {
    createDocument: jest.fn(async () => ticket(++issued)),
    submitDocument: jest.fn(async () => submitted),
    put: jest.fn(async (_file, _url, _headers, onProgress) => {
      onProgress(0.5);
      return 200;
    }),
  };
});

it('asks for an address with the size of the file, sends it, then submits', async () => {
  await expect(new DocumentUpload(file, details, ports).run(report)).resolves.toBe(submitted);
  expect(ports.createDocument).toHaveBeenCalledWith({ ...details, contentType: 'image/jpeg', sizeBytes: 1234 });
  expect(ports.put).toHaveBeenCalledWith(file, 'https://storage/1?signature=x', { 'Content-Type': 'image/jpeg' }, report, expect.anything());
  expect(ports.submitDocument).toHaveBeenCalledWith('doc-1');
  expect(progress).toEqual([0, 0.5, 1]);
});

it('repeats only the transfer after the connection was lost', async () => {
  ports.put.mockRejectedValueOnce(new Error('connection lost'));
  const upload = new DocumentUpload(file, details, ports);
  await expect(upload.run(report)).rejects.toThrow('connection lost');
  expect(ports.submitDocument).not.toHaveBeenCalled();

  await upload.run(report);
  expect(ports.createDocument).toHaveBeenCalledTimes(1);
  expect(ports.put.mock.calls.map((call) => call[1])).toEqual(['https://storage/1?signature=x', 'https://storage/1?signature=x']);
});

it('asks for a new address when storage refuses the old one', async () => {
  ports.put.mockResolvedValueOnce(403);
  const upload = new DocumentUpload(file, details, ports);
  await expect(upload.run(report)).rejects.toEqual(new StorageError(403));

  await upload.run(report);
  expect(ports.createDocument).toHaveBeenCalledTimes(2);
  expect(ports.submitDocument).toHaveBeenCalledWith('doc-2');
});

it('does not send the photo again when only the last call failed', async () => {
  ports.submitDocument.mockRejectedValueOnce(new ApiError({ status: 0, code: NETWORK_ERROR }));
  const upload = new DocumentUpload(file, details, ports);
  await expect(upload.run(report)).rejects.toThrow(NETWORK_ERROR);

  await upload.run(report);
  expect(ports.put).toHaveBeenCalledTimes(1);
  expect(ports.submitDocument).toHaveBeenCalledTimes(2);
});

it('starts over when the server refuses the stored file', async () => {
  ports.submitDocument.mockRejectedValueOnce(new ApiError({ status: 400, code: 'VALIDATION_FAILED' }));
  const upload = new DocumentUpload(file, details, ports);
  await expect(upload.run(report)).rejects.toThrow('VALIDATION_FAILED');

  await upload.run(report);
  expect(ports.createDocument).toHaveBeenCalledTimes(2);
  expect(ports.put).toHaveBeenCalledTimes(2);
});

it('stops the transfer when cancelled', async () => {
  ports.put.mockImplementation(
    (_file, _url, _headers, _progress, signal: AbortSignal) =>
      new Promise((_resolve, reject) => signal.addEventListener('abort', () => reject(new Error('aborted')))),
  );
  const upload = new DocumentUpload(file, details, ports);
  const running = upload.run(report);
  const outcome = expect(running).rejects.toThrow('aborted');
  await Promise.resolve();
  await Promise.resolve();
  upload.cancel();
  await outcome;
});

it('PUTs with exactly the signed headers: no Authorization, no Content-Length', async () => {
  mockUpload.mockImplementation(async (_uri, _url, options) => {
    options.onProgress({ bytesSent: 617, totalBytes: 1234 });
    return { status: 200, body: '', headers: {} };
  });
  const headers = { 'Content-Type': 'image/jpeg' };
  await expect(putFile(file, 'https://storage/1', headers, report, new AbortController().signal)).resolves.toBe(200);

  const [uri, url, options] = mockUpload.mock.calls[0];
  expect([uri, url]).toEqual([file.uri, 'https://storage/1']);
  expect(options).toMatchObject({ httpMethod: 'PUT', uploadType: 0 });
  expect(options.headers).toEqual(headers);
  expect(Object.keys(options.headers).map((name) => name.toLowerCase())).toEqual(['content-type']);
  expect(progress).toEqual([0.5]);
});
