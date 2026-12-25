# Live transit data for the emulator test

Two feeds in the shape Calgary Transit publishes ("GTFS Realtime"), made up: `vehicles.pb`, a
dozen buses and trains around downtown, and `updates.pb`, the buses expected at stop 5299
(1 St SW at 8 Av SW). They were made for the moment 1798300000 (seconds since 1970); the test
tells the app so, and the app moves their times to now. The routes and trips in them are real
ones of the timetable the feeds were made with; when the timetable has moved on, the app tells a
route by the number at the start of its name.
