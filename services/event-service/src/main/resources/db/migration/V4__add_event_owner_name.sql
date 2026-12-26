-- Display name of the organizer (administrator view). Existing events keep NULL.
ALTER TABLE events ADD COLUMN owner_name VARCHAR(255);
