-- Search and ride details show how punctual each driver is, from all completed rides of the last months. The load test
-- (infra/load) spent up to 90 ms on that count for twenty drivers; from this index alone it takes about 3 ms.
CREATE INDEX rides_driver_completed_idx ON ride.rides (driver_id, departure_at) INCLUDE (started_at) WHERE status = 'COMPLETED';
