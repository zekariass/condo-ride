-- Changes that need two people (database design §15, payments document §11), and the evidence for recorded transfers.

-- One asks, somebody else decides. Approving carries the change out in the same transaction, so there is no state
-- between "approved" and "done".
CREATE TABLE admin.approval_requests (
  id              uuid        NOT NULL,
  action_type     text        NOT NULL,                    -- MANUAL_SETTLEMENT, LIABILITY_REVERSAL, …
  target_type     text        NOT NULL,                    -- DRIVER, LIABILITY, GENERAL
  target_id       text        NOT NULL,
  payload         jsonb       NOT NULL,                    -- what the handler needs: ids and amounts
  summary         jsonb       NOT NULL,                    -- what the approver is shown; names are looked up when read
  reason          text        NOT NULL,
  status          text        NOT NULL DEFAULT 'PENDING',
  requested_by    uuid        NOT NULL,
  requested_at    timestamptz NOT NULL,
  expires_at      timestamptz NOT NULL,
  decided_by      uuid,                                    -- the requester for WITHDRAWN; NULL for EXPIRED
  decided_at      timestamptz,
  decision_reason text,
  version         int         NOT NULL DEFAULT 0,
  CONSTRAINT approval_requests_pkey PRIMARY KEY (id),
  CONSTRAINT approval_requests_requested_by_fkey FOREIGN KEY (requested_by) REFERENCES identity.staff_users (id),
  CONSTRAINT approval_requests_decided_by_fkey FOREIGN KEY (decided_by) REFERENCES identity.staff_users (id),
  CONSTRAINT approval_requests_status_check CHECK (status IN ('PENDING', 'EXECUTED', 'REJECTED', 'WITHDRAWN', 'EXPIRED')),
  -- ★ dual control: nobody decides on their own request, and only the requester withdraws it
  CONSTRAINT approval_requests_decider_check CHECK (CASE status
    WHEN 'EXECUTED' THEN decided_by IS NOT NULL AND decided_by <> requested_by
    WHEN 'REJECTED' THEN decided_by IS NOT NULL AND decided_by <> requested_by
    WHEN 'WITHDRAWN' THEN decided_by IS NOT NULL AND decided_by = requested_by
    ELSE decided_by IS NULL END),
  CONSTRAINT approval_requests_decided_check CHECK ((status = 'PENDING') = (decided_at IS NULL)),
  CONSTRAINT approval_requests_rejected_check CHECK (status <> 'REJECTED' OR decision_reason IS NOT NULL),
  CONSTRAINT approval_requests_expiry_check CHECK (expires_at > requested_at)
);
-- ★ one open request of a type per target
CREATE UNIQUE INDEX approval_requests_open_key ON admin.approval_requests (action_type, target_type, target_id)
  WHERE status = 'PENDING';
-- ★ a transfer is recorded once: its reference is free again only when the request came to nothing
CREATE UNIQUE INDEX approval_requests_transfer_key
  ON admin.approval_requests ((payload ->> 'method'), (payload ->> 'reference'))
  WHERE action_type = 'MANUAL_SETTLEMENT' AND status IN ('PENDING', 'EXECUTED');
CREATE INDEX approval_requests_newest_idx ON admin.approval_requests (requested_at DESC, id DESC);
CREATE INDEX approval_requests_decided_idx ON admin.approval_requests (decided_at DESC, id DESC)
  WHERE status <> 'PENDING';
CREATE INDEX approval_requests_target_idx ON admin.approval_requests (target_id, requested_at DESC, id DESC);
CREATE INDEX approval_requests_expiry_idx ON admin.approval_requests (expires_at) WHERE status = 'PENDING';

-- The receipt or statement behind a recorded transfer: a private object, read only through short-lived links.
CREATE TABLE settlement.transfer_evidence (
  id           uuid        NOT NULL,
  uploaded_by  uuid        NOT NULL,
  upload_key   text,                                       -- where the browser puts it; NULL once that object is deleted
  storage_key  text,                                       -- the checked copy, which no upload URL reaches
  content_type text        NOT NULL,
  size_bytes   bigint      NOT NULL,
  approval_id  uuid,                                       -- the request it belongs to; NULL until it is sent
  created_at   timestamptz NOT NULL,
  attached_at  timestamptz,
  CONSTRAINT transfer_evidence_pkey PRIMARY KEY (id),
  CONSTRAINT transfer_evidence_uploaded_by_fkey FOREIGN KEY (uploaded_by) REFERENCES identity.staff_users (id),
  CONSTRAINT transfer_evidence_approval_fkey FOREIGN KEY (approval_id) REFERENCES admin.approval_requests (id),
  CONSTRAINT transfer_evidence_approval_key UNIQUE (approval_id),
  CONSTRAINT transfer_evidence_type_check CHECK (content_type IN ('image/jpeg', 'image/png', 'application/pdf')),
  CONSTRAINT transfer_evidence_size_check CHECK (size_bytes BETWEEN 1 AND 10485760),
  CONSTRAINT transfer_evidence_attached_check CHECK ((approval_id IS NULL) = (storage_key IS NULL)
    AND (approval_id IS NULL) = (attached_at IS NULL))
);
CREATE INDEX transfer_evidence_uploads_idx ON settlement.transfer_evidence (created_at) WHERE upload_key IS NOT NULL;
