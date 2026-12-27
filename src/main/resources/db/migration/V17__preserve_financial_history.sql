ALTER TABLE accounts ADD COLUMN archived_at TIMESTAMPTZ;
ALTER TABLE accounts ADD COLUMN opening_balance NUMERIC(19, 2);

UPDATE accounts a
SET opening_balance = a.balance - COALESCE((
    SELECT SUM(CASE WHEN t.transaction_type = 'CREDIT' THEN t.amount ELSE -t.amount END)
    FROM transactions t
    WHERE t.account_id = a.id AND t.transaction_status = 'COMPLETED'
), 0);

ALTER TABLE accounts ALTER COLUMN opening_balance SET NOT NULL;

ALTER TABLE transactions ADD COLUMN cancelled_at TIMESTAMPTZ;

CREATE INDEX idx_transactions_account_date ON transactions (account_id, transaction_date);
CREATE INDEX idx_transactions_category_id ON transactions (category_id);