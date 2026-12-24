-- Feature flags (technical design §22, database design §15).
-- client_visible flags are returned to the apps by GET /v1/app-config; the server still enforces every flag.

CREATE TABLE admin.feature_flags (
  key            text        PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9_]*$'),
  enabled        boolean     NOT NULL,
  client_visible boolean     NOT NULL DEFAULT false,
  description    text        NOT NULL,
  scope          jsonb,                                                        -- optional targeting (community, route)
  updated_by     uuid,
  updated_at     timestamptz NOT NULL DEFAULT now()
);

INSERT INTO admin.feature_flags (key, enabled, client_visible, description) VALUES
  ('en_route_booking',         true,  true,  'Passengers may join a ride that is already on the way (driver must accept).'),
  ('doorstep_pickup',          false, true,  'Exact-pin (doorstep) pickup service with surcharge.'),
  ('digital_payments',         false, true,  'Pay with telebirr / CBE Birr through Chapa or ArifPay. Off until M6.'),
  ('arifpay',                  false, false, 'ArifPay provider availability.'),
  ('passenger_wallet',         false, true,  'Passenger deposited wallet (top-ups).'),
  ('promotions_on_cash_rides', false, false, 'Allow promotion redemption on cash rides.'),
  ('waitlist',                 false, true,  'Waitlist for full rides (P2).'),
  ('passenger_credit',         false, false, 'Kill switch: passenger credit. Off in every environment until D-07 is approved.');
