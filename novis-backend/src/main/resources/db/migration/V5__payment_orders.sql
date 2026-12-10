-- Razorpay top-ups ("Add money"). One row per Razorpay order; credited to the ledger at most once.
CREATE TABLE payment_orders (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  account_id BIGINT NOT NULL,
  provider VARCHAR(20) NOT NULL DEFAULT 'RAZORPAY',
  provider_order_id VARCHAR(64) NOT NULL UNIQUE,
  provider_payment_id VARCHAR(64),
  amount_minor BIGINT NOT NULL,
  charge_currency VARCHAR(10) NOT NULL,
  credit_amount DECIMAL(19,4) NOT NULL,
  credit_currency VARCHAR(10) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'CREATED',
  transaction_id BIGINT,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id),
  FOREIGN KEY (account_id) REFERENCES accounts(id),
  FOREIGN KEY (transaction_id) REFERENCES transactions(id)
);
