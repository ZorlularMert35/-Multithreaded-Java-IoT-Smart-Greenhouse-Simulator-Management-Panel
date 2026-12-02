package com.smartgreenhouse.tests;

import com.smartgreenhouse.simulator.Sensor;
import org.junit.*;

import static org.junit.Assert.*;

public class SensorTests {
    Sensor sensor;
    Thread threadSensor;
    @Before
    public void instantiateObject() {
        sensor = new Sensor(0.0, 0.0, 30);
        threadSensor = new Thread(new Sensor(0.0, 0.0, 30));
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
        assertEquals(23.3, sensor.getHumidityPerc(), 0);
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

}
