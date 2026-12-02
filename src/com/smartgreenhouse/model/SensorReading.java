package com.smartgreenhouse.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Shared immutable snapshot of a single sensor reading.
 * Supports both binary serialization and pipe-delimited wire/buffer text format:
 * DATA|SENSOR_ID|TIMESTAMP|STATUS|COORD_X|COORD_Y|TEMP|HUMIDITY|BATTERY
 */
public record SensorReading(
        String sensorId,
        LocalDateTime timestamp,
        String status,
        double coordinateX,
        double coordinateY,
        double ambientTemp,
        double humidityPerc,
        int batteryPerc
) implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final String PREFIX = "DATA";
    private static final String DELIMITER = "\\|";
    private static final int EXPECTED_PARTS = 9;
    private static final DateTimeFormatter TS_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /**
     * Compact constructor for basic validation.
     */
    public SensorReading {
        if (sensorId == null || sensorId.isBlank()) {
            throw new IllegalArgumentException("Sensor ID cannot be null or blank.");
        }
        if (timestamp == null) {
            timestamp = LocalDateTime.now();
        }
        if (status == null || status.isBlank()) {
            status = "OK";
        }
        if (batteryPerc < 0 || batteryPerc > 100) {
            throw new IllegalArgumentException("Battery percentage must be between 0 and 100.");
        }
    }

    /**
     * Serializes the reading into a single-line pipe-delimited string for TCP transmission
     * and fault-tolerant local outage buffering.
     */
    public String toWireFormat() {
        return String.format(
                Locale.US,
                "%s|%s|%s|%s|%.2f|%.2f|%.2f|%.2f|%d",
                PREFIX,
                sensorId,
                timestamp.format(TS_FORMATTER),
                status,
                coordinateX,
                coordinateY,
                ambientTemp,
                humidityPerc,
                batteryPerc
        );
    }

    /**
     * Parses a raw pipe-delimited line from TCP socket or local buffer file into a SensorReading.
     */
    public static SensorReading fromWireFormat(String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) {
            throw new IllegalArgumentException("Raw message cannot be null or empty.");
        }

        String[] parts = rawMessage.trim().split(DELIMITER);
        if (parts.length != EXPECTED_PARTS || !PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("Invalid wire packet format: " + rawMessage);
        }

        try {
            String id = parts[1];
            LocalDateTime ts = LocalDateTime.parse(parts[2], TS_FORMATTER);
            String st = parts[3];
            double x = Double.parseDouble(parts[4]);
            double y = Double.parseDouble(parts[5]);
            double temp = Double.parseDouble(parts[6]);
            double hum = Double.parseDouble(parts[7]);
            int bat = Integer.parseInt(parts[8]);

            return new SensorReading(id, ts, st, x, y, temp, hum, bat);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse SensorReading packet: " + rawMessage, e);
        }
    }

    /**
     * Human-readable log format matching the project specification.
     */
    public String toLogLine() {
        return String.format(
                Locale.US,
                "%s | %s | %s | %.2f | %.2f | %.2f | %.2f | %d",
                timestamp.format(TS_FORMATTER),
                status,
                sensorId,
                coordinateX,
                coordinateY,
                ambientTemp,
                humidityPerc,
                batteryPerc
        );
    }

    /**
     * Checks if temperature or battery exceeds critical greenhouse thresholds.
     */
    public boolean isCritical() {
        return ambientTemp > 35.0 || ambientTemp < 25.0 || batteryPerc < 15;
    }
}