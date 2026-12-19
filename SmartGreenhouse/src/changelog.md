Removed `this.targetTemp = initTemp;` on line 50 from `Sensor.java`, since `targetTemp` is also assigned when `startInertiaEngine()` gets called

Removed the initial conditional check `SensorReading.fromWireFormat()` since the callee already states that the parameter (Line 94 of `TCPServer.java`) is not null or empty.

Implemented battery depletion in `Sensor.java`: a scheduled task drains the charge with the inertia formula at 1%/s (roughly 8 minutes for a full charge) and interrupts the sensor thread once it reaches 0. The first drain step is delayed so readings start at 100%.

Updated `batteryPerc` to type `double` as proper battery depletion has been implemented

`SensorTests` now tests a sensor thread using reflection to test whether the temperature inertia engine or the battery depletion operations are functional

Added `HeatHumidityMap`, a spatial greenhouse environmental model with continuous temperature (heat) and humidity fields. `Sensor.updateCoordinates()` now re-samples both readings from these maps whenever a sensor moves, and the initial humidity is sampled from the humidity map at the sensor's position.

Updated `SensorMapPanel` with switchable "Sensors", "Heat Map" and "Humidity Map" views. The heat and humidity maps are rendered as colour-coded overlays with a value legend, and sensors are drawn on top of them.

Sensors can no longer share the same coordinate or overlap: `SensorMapPanel.tryMoveSensor()` (and drag handling) rejects moves that come closer than `MIN_SENSOR_SEPARATION` to another sensor.

Wired `DatabaseManager` into `Application` and `TCPServer` so telemetry is actually persisted. Added a "Historical Readings" tab (`HistoryPanel`) that queries the database for a selected sensor (or all sensors) and displays the readings in a sortable table plus a temperature/humidity trend chart.

`DatabaseManager` now falls back to a file-backed history store when the SQLite JDBC driver is not available, and gained `getRecentReadings(int limit)` and `getSensorIds()` query helpers for the history GUI.

Added a greenhouse heating control to `SensorMapPanel` (spinner in the map toolbar). `HeatHumidityMap` now supports a global temperature offset that raises the rendered heat map temperature, and `SensorMapPanel.setGreenhouseTemperatureOffset()` restarts the thermal inertia engine of every active sensor toward the new ambient temperature at its coordinates so all sensors detect the change. Added `Sensor.isRunning()` and tests covering the heat map offset and sensor inertia activation.