-- Bill PDFs moved from PVC-mounted directories (/data/pos, /data/accounts-statement) to the
-- Cloudflare R2 bucket; bill_path now holds the object key instead of an absolute file path.
UPDATE pos_transaction
SET bill_path = 'pos/' || regexp_replace(bill_path, '^.*/', '')
WHERE bill_path LIKE '/%';

UPDATE accounts_statement
SET bill_path = 'accounts-statement/' || regexp_replace(bill_path, '^.*/', '')
WHERE bill_path LIKE '/%';
