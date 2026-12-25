/**
 * Uploading one document: ask for an upload address, PUT the bytes straight to storage, then tell the server.
 *
 * `run` can be called again after a failure and continues where it stopped: a lost connection repeats the PUT to the
 * same address, and when only the last call failed the photo is not sent again. Storage gets exactly the headers the
 * server signed, never the app's Authorization header.
 */
import type { DocumentContentType, DocumentType, DriverDocument, NewDocument, UploadTicket } from '@/api/driver-types';

export interface PreparedFile {
  uri: string;
  contentType: DocumentContentType;
  /** Of the file as it is sent, after compression: storage refuses a body of any other length. */
  sizeBytes: number;
}

export interface DocumentDetails {
  type: DocumentType;
  vehicleId?: string;
  documentNumber?: string;
  expiresOn?: string;
}

export interface UploadPorts {
  createDocument(body: NewDocument): Promise<UploadTicket>;
  submitDocument(id: string): Promise<DriverDocument>;
  /** Resolves with the HTTP status; rejects when the connection fails or the upload is cancelled. */
  put(
    file: PreparedFile,
    url: string,
    headers: Record<string, string>,
    onProgress: (fraction: number) => void,
    signal: AbortSignal,
  ): Promise<number>;
}

/** Storage answered with something other than 2xx. */
export class StorageError extends Error {
  constructor(readonly status: number) {
    super(`storage ${status}`);
    this.name = 'StorageError';
  }
}

export class DocumentUpload {
  private ticket: UploadTicket | null = null;
  private stored = false;
  private readonly controller = new AbortController();

  constructor(
    private readonly file: PreparedFile,
    private readonly details: DocumentDetails,
    private readonly ports: UploadPorts,
  ) {}

  async run(onProgress: (fraction: number) => void): Promise<DriverDocument> {
    if (!this.stored) {
      onProgress(0);
      this.ticket ??= await this.ports.createDocument({
        ...this.details,
        contentType: this.file.contentType,
        sizeBytes: this.file.sizeBytes,
      });
      const { url, headers } = this.ticket.upload;
      const status = await this.ports.put(this.file, url, headers, onProgress, this.controller.signal);
      if (status < 200 || status >= 300) {
        // Expired or refused address: the next attempt asks for a new one. After a 5xx the same one is still good.
        if (status < 500) this.ticket = null;
        throw new StorageError(status);
      }
      this.stored = true;
      onProgress(1);
    }
    const { documentId } = this.ticket!;
    try {
      return await this.ports.submitDocument(documentId);
    } catch (error) {
      // The server looked at the file and refused it, so continuing with the same one cannot work.
      if (isRefusal(error)) {
        this.ticket = null;
        this.stored = false;
      }
      throw error;
    }
  }

  cancel(): void {
    this.controller.abort();
  }
}

function isRefusal(error: unknown): boolean {
  const status = (error as { problem?: { status?: number } } | null)?.problem?.status ?? 0;
  return status >= 400 && status < 500 && status !== 401 && status !== 429;
}
