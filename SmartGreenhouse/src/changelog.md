Removed `this.targetTemp = initTemp;` on line 50 from `Sensor.java`, since `targetTemp` is also assigned when `startInertiaEngine()` gets called

Removed the initial conditional check `SensorReading.fromWireFormat()` since the callee already states that the parameter (Line 94 of `TCPServer.java`) is not null or empty.

Implemented battery depletion in `Sensor.java`: a scheduled task drains the charge with the inertia formula at 1%/s (roughly 8 minutes for a full charge) and interrupts the sensor thread once it reaches 0. The first drain step is delayed so readings start at 100%.

Updated `batteryPerc` to type `double` as proper battery depletion has been implemented

`SensorTests` now tests a sensor thread using reflection to test whether the temperature inertia engine or the battery depletion operations are functional