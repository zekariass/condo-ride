-- Is a restored database whole? Each line is a rule and how many rows break it; all must be 0. infra/load/check.sql has
-- the rules for seats and bookings; the console's finance checks (Payments > Checks) say more about the money.
SELECT 'migrations that failed' AS rule, count(*) AS broken FROM flyway_schema_history WHERE NOT success
UNION ALL SELECT 'constraints not checked', count(*) FROM pg_constraint WHERE NOT convalidated
UNION ALL SELECT 'indexes that cannot be used', count(*) FROM pg_index WHERE NOT (indisvalid AND indisready)
UNION ALL SELECT 'journals that do not balance', count(*) FROM (SELECT 1 FROM ledger.ledger_postings GROUP BY journal_id, currency
  HAVING sum(CASE direction WHEN 'DEBIT' THEN amount_minor ELSE -amount_minor END) <> 0) x
UNION ALL SELECT 'balances that differ from their postings', count(*) FROM ledger.ledger_accounts a
  JOIN ledger.account_balances b ON b.account_id = a.id
  WHERE b.balance_minor <> coalesce((SELECT sum(CASE WHEN p.direction = a.normal_balance THEN p.amount_minor ELSE -p.amount_minor END)
    FROM ledger.ledger_postings p WHERE p.account_id = a.id), 0);
