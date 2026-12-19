package com.smartgreenhouse.tests;

import com.smartgreenhouse.database.DatabaseManager;
import com.smartgreenhouse.gui.SensorMapPanel;
import com.smartgreenhouse.model.SensorReading;
import com.smartgreenhouse.simulator.HeatHumidityMap;
import com.smartgreenhouse.simulator.Sensor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class MapAndHistoryTests {

    @Before
    public void resetTemperatureOffsetBefore() {
        HeatHumidityMap.setTemperatureOffset(0.0);
    }

    @After
    public void resetTemperatureOffsetAfter() {
        HeatHumidityMap.setTemperatureOffset(0.0);
    }

    @Test
    public void heatAndHumidityMapsVaryAcrossGreenhouseAndStayInRange() {
        double tempA = HeatHumidityMap.temperatureAt(100, 100);
        double tempB = HeatHumidityMap.temperatureAt(400, 150);
        double humidityA = HeatHumidityMap.humidityAt(100, 100);
        double humidityB = HeatHumidityMap.humidityAt(400, 150);

        assertNotEquals(tempA, tempB, 1e-6);
        assertNotEquals(humidityA, humidityB, 1e-6);
        assertTrue(tempA >= HeatHumidityMap.MIN_TEMPERATURE && tempA <= HeatHumidityMap.MAX_TEMPERATURE);
        assertTrue(tempB >= HeatHumidityMap.MIN_TEMPERATURE && tempB <= HeatHumidityMap.MAX_TEMPERATURE);
        assertTrue(humidityA >= HeatHumidityMap.MIN_HUMIDITY && humidityA <= HeatHumidityMap.MAX_HUMIDITY);
        assertTrue(humidityB >= HeatHumidityMap.MIN_HUMIDITY && humidityB <= HeatHumidityMap.MAX_HUMIDITY);
    }

    @Test
    public void mapPanelPreventsSensorsFromSharingACoordinateOrOverlapping() {
        Sensor first = new Sensor(100, 100, 20.0);
        Sensor second = new Sensor(250, 180, 20.0);
        SensorMapPanel panel = new SensorMapPanel(Arrays.asList(first, second));

        assertFalse(panel.isPositionFree(first, 250, 180));
        assertFalse(panel.isPositionFree(first, 255, 185));
        assertFalse(panel.tryMoveSensor(first, 250, 180));
        assertEquals(100, first.getCoordinateX(), 0);
        assertEquals(100, first.getCoordinateY(), 0);

        assertTrue(panel.isPositionFree(first, 400, 120));
        assertTrue(panel.tryMoveSensor(first, 400, 120));
        assertEquals(400, first.getCoordinateX(), 0);
        assertEquals(120, first.getCoordinateY(), 0);
        assertEquals(HeatHumidityMap.temperatureAt(400, 120), first.getTemp(), 1e-9);
        assertEquals(HeatHumidityMap.humidityAt(400, 120), first.getHumidity(), 1e-9);
    }

    @Test
    public void greenhouseHeatingRaisesHeatMapTemperature() {
        double baseline = HeatHumidityMap.temperatureAt(100, 100);
        HeatHumidityMap.setTemperatureOffset(5.0);

        assertEquals(5.0, HeatHumidityMap.getTemperatureOffset(), 1e-9);
        assertEquals(5.0, HeatHumidityMap.temperatureAt(100, 100) - baseline, 1e-9);
        assertTrue(HeatHumidityMap.temperatureAt(100, 100) > baseline);
    }

    @Test
    public void mapPanelHeatingStartsInertiaEngineForAllActiveSensors() throws Exception {
        Sensor first = new Sensor(100, 100, HeatHumidityMap.temperatureAt(100, 100));
        Sensor second = new Sensor(250, 180, HeatHumidityMap.temperatureAt(250, 180));
        List<Sensor> sensors = Arrays.asList(first, second);
        SensorMapPanel panel = new SensorMapPanel(sensors);

        try {
            // Simulate started sensor threads so the heating control reaches them.
            Field runningField = Sensor.class.getDeclaredField("running");
            runningField.setAccessible(true);
            runningField.setBoolean(first, true);
            runningField.setBoolean(second, true);

            double firstBefore = first.getTemp();
            double secondBefore = second.getTemp();

            panel.setGreenhouseTemperatureOffset(5.0);

            assertEquals(5.0, HeatHumidityMap.getTemperatureOffset(), 1e-9);

            long deadline = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline
                    && (first.getTemp() <= firstBefore || second.getTemp() <= secondBefore)) {
                Thread.sleep(25);
            }

            assertTrue("first sensor did not detect the heating",
                    first.getTemp() > firstBefore);
            assertTrue("second sensor did not detect the heating",
                    second.getTemp() > secondBefore);
            assertTrue(first.getTemp()
                    <= HeatHumidityMap.temperatureAt(100, 100) + 1e-9);
            assertTrue(second.getTemp()
                    <= HeatHumidityMap.temperatureAt(250, 180) + 1e-9);
        } finally {
            first.stop();
            second.stop();
        }
    }

    @Test
    public void databaseStoresAndQueriesHistoricalReadings() throws Exception {
        Path dir = Files.createTempDirectory("sg-db-test-");
        Path dbFile = dir.resolve("test.db");
        try {
            DatabaseManager db = new DatabaseManager(dbFile.toString());
            LocalDateTime base = LocalDateTime.of(2026, 1, 1, 12, 0);
            for (int i = 0; i < 5; i++) {
                db.insertReading(new SensorReading(
                        "sensor-1", base.plusSeconds(i), "OK",
                        i, i, 20.0 + i, 50.0 + i, 90.0 - i));
            }
            db.insertReading(new SensorReading(
                    "sensor-2", base.plusSeconds(10), "CRITICAL",
                    10, 20, 40.0, 30.0, 10.0));

            List<SensorReading> recent = db.getRecentReadings("sensor-1", 3);
            assertEquals(3, recent.size());
            assertEquals(22.0, recent.get(0).ambientTemp(), 1e-9);
            assertEquals(24.0, recent.get(2).ambientTemp(), 1e-9);

            assertEquals(6, db.getRecentReadings(10).size());
            assertEquals(Arrays.asList("sensor-1", "sensor-2"), db.getSensorIds());
            assertEquals(1, db.getRecentAlerts(5).size());

            DatabaseManager reopened = new DatabaseManager(dbFile.toString());
            assertEquals(5, reopened.getRecentReadings("sensor-1", 100).size());
            assertEquals(1, reopened.getRecentAlerts(5).size());
        } finally {
            try (Stream<Path> paths = Files.walk(dir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }
}
