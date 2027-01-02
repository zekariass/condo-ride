-- Finance sends the money that is owed back, and writes down how (payments §6.9). No provider can do it for us yet.

ALTER TABLE payment.refunds ADD COLUMN method text;
ALTER TABLE payment.refunds ADD COLUMN reference text;       -- of the bank or telebirr, in capitals and without spaces
ALTER TABLE payment.refunds ADD COLUMN sent_on date;         -- in Addis Ababa
ALTER TABLE payment.refunds ADD COLUMN recorded_by uuid;
ALTER TABLE payment.refunds ADD COLUMN approval_id uuid;     -- for an amount that one person may not record alone
ALTER TABLE payment.refunds ADD CONSTRAINT refunds_recorded_by_fkey FOREIGN KEY (recorded_by)
  REFERENCES identity.staff_users (id);
ALTER TABLE payment.refunds ADD CONSTRAINT refunds_approval_fkey FOREIGN KEY (approval_id)
  REFERENCES admin.approval_requests (id);
ALTER TABLE payment.refunds ADD CONSTRAINT refunds_method_check CHECK (method IN ('BANK_TRANSFER', 'TELEBIRR'));
-- ★ sent only with the transfer that proves it, and who wrote it down
ALTER TABLE payment.refunds ADD CONSTRAINT refunds_sent_check CHECK (CASE status
  WHEN 'SUCCEEDED' THEN num_nonnulls(method, reference, sent_on, recorded_by) = 4
  ELSE num_nonnulls(method, reference, sent_on, recorded_by, approval_id) = 0 END);
-- ★ one transfer pays one refund
ALTER TABLE payment.refunds ADD CONSTRAINT refunds_transfer_key UNIQUE (method, reference);
CREATE INDEX refunds_sent_idx ON payment.refunds (completed_at DESC, id DESC) WHERE status = 'SUCCEEDED';

-- ★ the same while a request waits
CREATE UNIQUE INDEX approval_requests_refund_transfer_key
  ON admin.approval_requests ((payload ->> 'method'), (payload ->> 'reference'))
  WHERE action_type = 'REFUND_SENT' AND status IN ('PENDING', 'EXECUTED');

-- The receipt belongs to a request, or to the refund when nobody had to be asked
ALTER TABLE settlement.transfer_evidence ADD COLUMN refund_id uuid;
ALTER TABLE settlement.transfer_evidence ADD CONSTRAINT transfer_evidence_refund_fkey FOREIGN KEY (refund_id)
  REFERENCES payment.refunds (id);
ALTER TABLE settlement.transfer_evidence ADD CONSTRAINT transfer_evidence_refund_key UNIQUE (refund_id);
ALTER TABLE settlement.transfer_evidence DROP CONSTRAINT transfer_evidence_attached_check;
ALTER TABLE settlement.transfer_evidence ADD CONSTRAINT transfer_evidence_attached_check
  CHECK (num_nonnulls(approval_id, refund_id) <= 1
    AND (num_nonnulls(approval_id, refund_id) = 1) = (storage_key IS NOT NULL)
    AND (num_nonnulls(approval_id, refund_id) = 1) = (attached_at IS NOT NULL));
