package com.smartgreenhouse.database;

import com.smartgreenhouse.model.SensorReading;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Thread-safe SQLite persistence manager for storing sensor telemetry and critical alerts.
 * Provides historical query methods for the Swing GUI charts.
 */
public class DatabaseManager {
    private static final String DEFAULT_DB_PATH = "data/smart_greenhouse.db";
    private static final DateTimeFormatter TS_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final String jdbcUrl;
    private final Object dbLock = new Object();

    public DatabaseManager() {
        this(DEFAULT_DB_PATH);
    }

    public DatabaseManager(String dbFilePath) {
        try {
            Path path = Path.of(dbFilePath);
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
        } catch (Exception e) {
            System.err.println("[DB] Failed to create database directory: " + e.getMessage());
        }
        this.jdbcUrl = "jdbc:sqlite:" + dbFilePath;
        initializeSchema();
    }

    /**
     * Creates required tables and indexes if they do not exist.
     */
    private void initializeSchema() {
        String createReadingsTable = """
                CREATE TABLE IF NOT EXISTS sensor_readings (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    sensor_id TEXT NOT NULL,
                    timestamp TEXT NOT NULL,
                    status TEXT NOT NULL,
                    coord_x REAL NOT NULL,
                    coord_y REAL NOT NULL,
                    ambient_temp REAL NOT NULL,
                    humidity_perc REAL NOT NULL,
                    battery_perc INTEGER NOT NULL
                );
                """;

        String createIndex = """
                CREATE INDEX IF NOT EXISTS idx_readings_sensor_ts
                ON sensor_readings (sensor_id, timestamp);
                """;

        String createAlertsTable = """
                CREATE TABLE IF NOT EXISTS alerts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    sensor_id TEXT NOT NULL,
                    timestamp TEXT NOT NULL,
                    alert_message TEXT NOT NULL
                );
                """;

        synchronized (dbLock) {
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                Statement stmt = conn.createStatement()) {
                stmt.execute("PRAGMA journal_mode=WAL;");
                stmt.execute(createReadingsTable);
                stmt.execute(createIndex);
                stmt.execute(createAlertsTable);
                System.out.println("[DB] SQLite schema initialized successfully (" + jdbcUrl + ")");
            } catch (SQLException e) {
                System.err.println("[DB] Schema initialization error: " + e.getMessage());
            }
        }
    }

    /**
     * Inserts a new SensorReading into SQLite in a thread-safe manner.
     * Automatically logs an alert entry if the reading crosses critical thresholds.
     */
    public void insertReading(SensorReading reading) {
        if (reading == null) {
            return;
        }

        String insertSql = """
                INSERT INTO sensor_readings
                (sensor_id, timestamp, status, coord_x, coord_y, ambient_temp, humidity_perc, battery_perc)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?);
                """;

        synchronized (dbLock) {
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(insertSql)) {

                pstmt.setString(1, reading.sensorId());
                pstmt.setString(2, reading.timestamp().format(TS_FORMATTER));
                pstmt.setString(3, reading.status());
                pstmt.setDouble(4, reading.coordinateX());
                pstmt.setDouble(5, reading.coordinateY());
                pstmt.setDouble(6, reading.ambientTemp());
                pstmt.setDouble(7, reading.humidityPerc());
                pstmt.setDouble(8, reading.batteryPerc());
                pstmt.executeUpdate();

                if (reading.isCritical()) {
                    insertAlertInternal(conn, reading);
                }
            } catch (SQLException e) {
                System.err.println("[DB] Failed to insert reading for " + reading.sensorId() + ": " + e.getMessage());
            }
        }
    }

    private void insertAlertInternal(Connection conn, SensorReading reading) throws SQLException {
        String alertSql = "INSERT INTO alerts (sensor_id, timestamp, alert_message) VALUES (?, ?, ?);";
        String msg = String.format(
                "CRITICAL threshold exceeded -> Temp: %.2f C, Battery: %.2f%%",
                reading.ambientTemp(),
                reading.batteryPerc()
        );

        try (PreparedStatement pstmt = conn.prepareStatement(alertSql)) {
            pstmt.setString(1, reading.sensorId());
            pstmt.setString(2, reading.timestamp().format(TS_FORMATTER));
            pstmt.setString(3, msg);
            pstmt.executeUpdate();
        }
    }

    /**
     * Fetches the most recent N readings for a specific sensor in chronological order (oldest to newest).
     * Designed for Zeynep's Swing time-series charts.
     */
    public List<SensorReading> getRecentReadings(String sensorId, int limit) {
        String querySql = """
                SELECT sensor_id, timestamp, status, coord_x, coord_y, ambient_temp, humidity_perc, battery_perc
                FROM sensor_readings
                WHERE sensor_id = ?
                ORDER BY id DESC
                LIMIT ?;
                """;

        List<SensorReading> results = new ArrayList<>();

        synchronized (dbLock) {
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(querySql)) {

                pstmt.setString(1, sensorId);
                pstmt.setInt(2, limit);

                try (ResultSet rs = pstmt.executeQuery()) {
                    while (rs.next()) {
                        results.add(new SensorReading(
                                rs.getString("sensor_id"),
                                LocalDateTime.parse(rs.getString("timestamp"), TS_FORMATTER),
                                rs.getString("status"),
                                rs.getDouble("coord_x"),
                                rs.getDouble("coord_y"),
                                rs.getDouble("ambient_temp"),
                                rs.getDouble("humidity_perc"),
                                rs.getDouble("battery_perc")
                        ));
                    }
                }
            } catch (SQLException e) {
                System.err.println("[DB] Failed to query recent readings: " + e.getMessage());
            }
        }

        // Reverse so the chart plots from oldest to newest
        Collections.reverse(results);
        return results;
    }

    /**
     * Returns the latest recorded alert messages for the GUI alert panel.
     */
    public List<String> getRecentAlerts(int limit) {
        String querySql = "SELECT sensor_id, timestamp, alert_message FROM alerts ORDER BY id DESC LIMIT ?;";
        List<String> alerts = new ArrayList<>();

        synchronized (dbLock) {
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(querySql)) {

                pstmt.setInt(1, limit);
                try (ResultSet rs = pstmt.executeQuery()) {
                    while (rs.next()) {
                        alerts.add(String.format("[%s] %s: %s",
                                rs.getString("timestamp"),
                                rs.getString("sensor_id"),
                                rs.getString("alert_message")));
                    }
                }
            } catch (SQLException e) {
                System.err.println("[DB] Failed to query alerts: " + e.getMessage());
            }
        }
        return alerts;
    }
}