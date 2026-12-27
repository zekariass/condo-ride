-- Nothing may be wrong after the load: each line is a rule and how many rows break it. All must be 0.
SELECT 'seats counted twice or not at all' AS rule, count(*) AS broken FROM (
  SELECT 1 FROM ride.ride_segments s
  LEFT JOIN booking.booking_segment_allocations a ON a.ride_id = s.ride_id AND a.segment_seq = s.seq AND a.status = 'ACTIVE'
  GROUP BY s.ride_id, s.seq, s.seats_reserved HAVING s.seats_reserved <> coalesce(sum(a.seats), 0)) x
UNION ALL SELECT 'more seats than the car has', count(*) FROM ride.ride_segments WHERE seats_reserved > capacity_seats
UNION ALL SELECT 'two active bookings of a person on a ride', count(*) FROM (SELECT 1 FROM booking.bookings
  WHERE status IN ('HELD', 'PENDING_DRIVER_APPROVAL', 'CONFIRMED', 'BOARDED') GROUP BY ride_id, booker_user_id HAVING count(*) > 1) x
UNION ALL SELECT 'bookings without their seats', count(*) FROM booking.bookings b WHERE status = 'CONFIRMED'
  AND NOT EXISTS (SELECT 1 FROM booking.booking_segment_allocations a WHERE a.booking_id = b.id AND a.status = 'ACTIVE')
UNION ALL SELECT 'events not delivered after 30 seconds', count(*) FROM platform.event_publication
  WHERE completion_date IS NULL AND publication_date < now() - interval '30 seconds';
