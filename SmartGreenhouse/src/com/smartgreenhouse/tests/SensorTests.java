package com.smartgreenhouse.tests;

import com.smartgreenhouse.simulator.HeatHumidityMap;
import com.smartgreenhouse.simulator.Sensor;
import org.junit.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

public class SensorTests {
    Sensor sensor;

    @Before
    public void instantiateObject() {
        sensor = new Sensor(0.0, 0.0, 30);
    }

    /** Cancel any engine task a test may have started, so tests stay isolated. */
    @After
    public void cleanUp() {
        sensor.stop();
    }

    // ---------- reflection helpers (the engines are private in Sensor) ----------

    /**
     * Sets the specified field in the class Sensor by setting its accessibility to true
     * @param target Target Object
     * @param name Name of the field
     * @param value Value to be set (primitives autoboxed to Object equivalents)
     * @throws Exception
     */
    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = Sensor.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /**
     * Gets the specified field in the class Sensor
     * @param target Target Object
     * @param name Name of the field
     * @return The value of the field as an Object
     * @throws Exception
     */
    private static Object getField(Object target, String name) throws Exception {
        Field field = Sensor.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    /**
     * Calls the specified private method in the class Sensor by setting its accessibility to true
     * @param target Target Object
     * @param name Name of the private method
     * @throws Exception
     */
    private static void callPrivate(Object target, String name) throws Exception {
        Method method = Sensor.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    /**
     * Awaits for timeout condition
     * @param condition BooleanSupplier to re-evaluate the condition with each poll
     * @param timeoutMs Timeout in milliseconds
     */
    private static void awaitCondition(BooleanSupplier condition, long timeoutMs) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("Interrupted while waiting for condition");
            }
        }
        fail("Condition was not met within " + timeoutMs + " ms");
    }


    @Test
    public void updatableCoordinates() {
        sensor.updateCoordinates(1.0, 1.0);
        assertEquals(1.0, sensor.getCoordinateX(), 0);
        assertEquals(1.0, sensor.getCoordinateY(), 0);
    }

    @Test
    public void updatableHumidity() {
        sensor.updateHumidity(23.3);
        assertEquals(23.3, sensor.getHumidity(), 0);
    }

    @Test
    public void movingSensorResamplesTemperatureAndHumidityFromMaps() {
        double oldTemp = sensor.getTemp();
        double oldHumidity = sensor.getHumidity();

        sensor.updateCoordinates(100, 100);
        assertEquals(HeatHumidityMap.temperatureAt(100, 100), sensor.getTemp(), 1e-9);
        assertEquals(HeatHumidityMap.humidityAt(100, 100), sensor.getHumidity(), 1e-9);
        assertTrue("temperature did not change after moving", Math.abs(sensor.getTemp() - oldTemp) > 1e-9);
        assertTrue("humidity did not change after moving", Math.abs(sensor.getHumidity() - oldHumidity) > 1e-9);

        double tempAtFirst = sensor.getTemp();
        double humidityAtFirst = sensor.getHumidity();
        sensor.updateCoordinates(400, 150);
        assertEquals(HeatHumidityMap.temperatureAt(400, 150), sensor.getTemp(), 1e-9);
        assertEquals(HeatHumidityMap.humidityAt(400, 150), sensor.getHumidity(), 1e-9);
        assertTrue("temperature did not change on second move", Math.abs(sensor.getTemp() - tempAtFirst) > 1e-9);
        assertTrue("humidity did not change on second move", Math.abs(sensor.getHumidity() - humidityAtFirst) > 1e-9);
    }

    @Test
    public void settableOutage() {
        sensor.setSimulatedOutage(true);
        assertTrue(sensor.getSimulatedOutage());
    }

    @Test
    public void createdID() {
        assertNotNull(sensor.getId());
    }

    @Test
    public void uniqueIDs() {
        Sensor sensor1 = new Sensor(0.0, 0.0, 30);
        assertNotEquals(sensor1, sensor);
    }

    /**
     * Fixed: the old version read a removed "interrupted" field and wrapped a different
     * Sensor in threadSensor. stop() now stops both engines and interrupts the sensor
     * thread, all of which are observable through the private fields via reflection.
     */
    @Test
    public void isStoppable() throws Exception {
        Thread sensorThread = new Thread(() -> { }, "dummy-sensor-thread");
        setField(sensor, "running", true);
        setField(sensor, "sensorThread", sensorThread);
        callPrivate(sensor, "startBatteryEngine");
        sensor.startInertiaEngine(40.0);
        assertNotNull(getField(sensor, "batteryTask"));
        assertNotNull(getField(sensor, "inertiaTask"));

        sensor.stop();

        assertFalse((Boolean) getField(sensor, "running"));
        assertTrue(sensorThread.isInterrupted());
        assertNull(getField(sensor, "batteryTask"));
        assertNull(getField(sensor, "inertiaTask"));
    }

    // ---------- temperature inertia engine ----------

    @Test
    public void batteryStartsAtFull() {
        assertEquals(100.0, sensor.getBatteryPerc(), 0.0);
    }

    /** One inertia step closes exactly 10% of the gap between temp and targetTemp. */
    @Test
    public void inertiaStepClosesTenPercentOfGap() throws Exception {
        setField(sensor, "temp", 20.0);
        setField(sensor, "targetTemp", 40.0);

        callPrivate(sensor, "inertiaStep");

        assertEquals(22.0, sensor.getTemp(), 1e-9);
    }

    /** Repeated steps converge on a higher target from below without overshooting. */
    @Test
    public void inertiaConvergesFromBelowWithoutOvershooting() throws Exception {
        setField(sensor, "temp", 20.0);
        setField(sensor, "targetTemp", 40.0);
        double previous = sensor.getTemp();


        // Call the private method 200 times to test whether the temperature goes above the specified target value
        for (int i = 0; i < 200; i++) {
            callPrivate(sensor, "inertiaStep");
            double current = sensor.getTemp();
            assertTrue("temperature overshot the target", current <= 40.0 + 1e-6);
            assertTrue("temperature moved away from the target", current >= previous - 1e-6);
            previous = current;
        }
        assertEquals(40.0, sensor.getTemp(), 1e-6);
    }

    /** The same logic must cool the sensor down when the target is lower. */
    @Test
    public void inertiaCoolsFromAboveWithoutOvershooting() throws Exception {
        setField(sensor, "temp", 50.0);
        setField(sensor, "targetTemp", 20.0);
        double previous = sensor.getTemp();

        for (int i = 0; i < 200; i++) {
            callPrivate(sensor, "inertiaStep");
            double current = sensor.getTemp();
            assertTrue("temperature overshot the target", current >= 20.0 - 1e-6);
            assertTrue("temperature moved away from the target", current <= previous + 1e-6);
            previous = current;
        }
        assertEquals(20.0, sensor.getTemp(), 1e-6);
    }

    /** startInertiaEngine() actually schedules steps; stopInertiaEngine() halts them. */
    @Test
    public void inertiaEngineSchedulesAndStops() throws Exception {
        setField(sensor, "temp", 20.0);
        sensor.startInertiaEngine(40.0);

        // The first argument gets re-evaluated with each poll
        awaitCondition(() -> sensor.getTemp() > 20.0, 1000);
        assertTrue(sensor.getTemp() <= 40.0);
        assertNotNull(getField(sensor, "inertiaTask"));

        sensor.stopInertiaEngine();
        Thread.sleep(100); // let a possibly in-flight step finish
        double stoppedAt = sensor.getTemp();
        Thread.sleep(1200);
        assertEquals(stoppedAt, sensor.getTemp(), 0.0);
        assertNull(getField(sensor, "inertiaTask"));
    }

    // ---------- battery drainage engine ----------

    /** One drain step removes 1% of a full charge: 100 -> 99 -> 98.01 ... */
    @Test
    public void batteryStepDrainsOnePercentOfCurrentCharge() throws Exception {
        setField(sensor, "batteryPerc", 100.0);
        setField(sensor, "running", true);

        callPrivate(sensor, "updateBattery");
        assertEquals(99.0, sensor.getBatteryPerc(), 1e-9);
        callPrivate(sensor, "updateBattery");
        assertEquals(98.01, sensor.getBatteryPerc(), 1e-9);
    }

    /** Drain is exponential decay: strictly decreasing, never negative, reaches zero. */
    @Test
    public void batteryDrainIsMonotonicAndNeverNegative() throws Exception {
        setField(sensor, "batteryPerc", 100.0);
        setField(sensor, "running", true);
        double previous = sensor.getBatteryPerc();

        for (int i = 0; i < 600; i++) {
            callPrivate(sensor, "updateBattery");
            double current = sensor.getBatteryPerc();
            assertTrue("battery went negative", current >= 0.0);
            assertTrue("battery charge increased", current <= previous + 1e-9);
            previous = current;
        }
        assertEquals(0.0, sensor.getBatteryPerc(), 0.0);
    }

    /** Crossing the 1% threshold clamps to zero, cancels engines and interrupts the thread. */
    @Test
    public void batteryDepletionStopsSensorAndInterruptsThread() throws Exception {
        Thread sensorThread = new Thread(() -> { }, "dummy-sensor-thread");
        setField(sensor, "batteryPerc", 0.5);
        setField(sensor, "running", true);
        setField(sensor, "sensorThread", sensorThread);
        callPrivate(sensor, "startBatteryEngine");
        sensor.startInertiaEngine(40.0);
        assertNotNull(getField(sensor, "batteryTask"));
        assertNotNull(getField(sensor, "inertiaTask"));

        callPrivate(sensor, "updateBattery");

        assertEquals(0.0, sensor.getBatteryPerc(), 0.0);
        assertFalse((Boolean) getField(sensor, "running"));
        assertTrue(sensorThread.isInterrupted());
        assertNull(getField(sensor, "batteryTask"));
        assertNull(getField(sensor, "inertiaTask"));
    }

    /** The scheduler delays the first drain so telemetry starts at 100%, then drains. */
    @Test
    public void batteryEngineStartsAfterInitialDelayAndCanBeStopped() throws Exception {
        setField(sensor, "running", true);
        callPrivate(sensor, "startBatteryEngine");

        assertEquals(100.0, sensor.getBatteryPerc(), 0.0);
        awaitCondition(() -> sensor.getBatteryPerc() < 100.0, 2000);
        assertTrue(sensor.getBatteryPerc() > 0.0 && sensor.getBatteryPerc() <= 99.0 + 1e-9);
        assertNotNull(getField(sensor, "batteryTask"));

        sensor.stopBatteryEngine();
        double stoppedAt = sensor.getBatteryPerc();
        Thread.sleep(1200);
        assertEquals(stoppedAt, sensor.getBatteryPerc(), 0.0);
        assertNull(getField(sensor, "batteryTask"));
    }
}
