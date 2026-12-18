package com.smartgreenhouse.database;

import com.smartgreenhouse.model.SensorReading;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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
import java.util.Set;
import java.util.TreeSet;

/**
 * Thread-safe persistence manager for storing sensor telemetry and critical alerts.
 * Uses SQLite when the JDBC driver is available; otherwise transparently falls back to
 * a file-backed store using the same wire format so the GUI history still works.
 * Provides historical query methods for the Swing GUI charts and tables.
 */
public class DatabaseManager {
    private static final String DEFAULT_DB_PATH = "data/smart_greenhouse.db";
    private static final DateTimeFormatter TS_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final String jdbcUrl;
    private final Path fallbackFile;
    private final Object dbLock = new Object();
    private boolean sqliteAvailable;

    private final List<SensorReading> fallbackReadings = new ArrayList<>();
    private final List<String> fallbackAlerts = new ArrayList<>();

    public DatabaseManager() {
        this(DEFAULT_DB_PATH);
    }

    public DatabaseManager(String dbFilePath) {
        Path path = Path.of(dbFilePath);
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
        } catch (Exception e) {
            System.err.println("[DB] Failed to create database directory: " + e.getMessage());
        }
        this.jdbcUrl = "jdbc:sqlite:" + dbFilePath;
        this.fallbackFile = Path.of(dbFilePath + ".fallback");

        boolean sqliteReady = false;
        try {
            Class.forName("org.sqlite.JDBC");
            sqliteReady = initializeSchema();
        } catch (ClassNotFoundException e) {
            System.err.println("[DB] SQLite JDBC driver not found on classpath; using file-backed fallback store.");
        }

        this.sqliteAvailable = sqliteReady;
        if (!sqliteReady) {
            loadFallbackStore();
        }
    }

    /**
     * Creates required tables and indexes if they do not exist.
     * @return true if SQLite is usable, false otherwise
     */
    private boolean initializeSchema() {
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
                return true;
            } catch (SQLException e) {
                System.err.println("[DB] SQLite unavailable (" + e.getMessage() + "); using file-backed fallback store.");
                return false;
            }
        }
    }

    private void loadFallbackStore() {
        synchronized (dbLock) {
            if (!Files.exists(fallbackFile)) {
                System.out.println("[DB] Using file-backed history store: " + fallbackFile);
                return;
            }
            try {
                for (String line : Files.readAllLines(fallbackFile, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) {
                        continue;
                    }
                    try {
                        SensorReading reading = SensorReading.fromWireFormat(line);
                        fallbackReadings.add(reading);
                        if (reading.isCritical()) {
                            fallbackAlerts.add(formatAlertLine(reading));
                        }
                    } catch (IllegalArgumentException ignored) {
                        // Skip corrupted fallback lines rather than failing startup.
                    }
                }
                System.out.println("[DB] Loaded " + fallbackReadings.size()
                        + " historical readings from file-backed store: " + fallbackFile);
            } catch (IOException e) {
                System.err.println("[DB] Failed to load fallback history store: " + e.getMessage());
            }
        }
    }

    private void persistFallbackReading(SensorReading reading) {
        try {
            if (fallbackFile.getParent() != null) {
                Files.createDirectories(fallbackFile.getParent());
            }
            Files.writeString(
                    fallbackFile,
                    reading.toWireFormat() + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException e) {
            System.err.println("[DB] Failed to persist fallback reading: " + e.getMessage());
        }
    }

    private String formatAlertLine(SensorReading reading) {
        String message = String.format(
                "CRITICAL threshold exceeded -> Temp: %.2f C, Battery: %.2f%%",
                reading.ambientTemp(),
                reading.batteryPerc()
        );
        return String.format("[%s] %s: %s",
                reading.timestamp().format(TS_FORMATTER),
                reading.sensorId(),
                message);
    }

    /**
     * Inserts a new SensorReading into storage in a thread-safe manner.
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
            if (!sqliteAvailable) {
                fallbackReadings.add(reading);
                if (reading.isCritical()) {
                    fallbackAlerts.add(formatAlertLine(reading));
                }
                persistFallbackReading(reading);
                return;
            }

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
     * Fetches the most recent N readings across all sensors in chronological order
     * (oldest to newest).
     */
    public List<SensorReading> getRecentReadings(int limit) {
        return queryRecentReadings(null, limit);
    }

    /**
     * Fetches the most recent N readings for a specific sensor in chronological order
     * (oldest to newest). A null or blank sensor ID returns readings from all sensors.
     * Designed for the Swing history table and time-series charts.
     */
    public List<SensorReading> getRecentReadings(String sensorId, int limit) {
        String filter = (sensorId == null || sensorId.isBlank()) ? null : sensorId;
        return queryRecentReadings(filter, limit);
    }

    private List<SensorReading> queryRecentReadings(String sensorId, int limit) {
        int safeLimit = Math.max(0, limit);
        List<SensorReading> results = new ArrayList<>();
        if (safeLimit == 0) {
            return results;
        }

        synchronized (dbLock) {
            if (!sqliteAvailable) {
                for (int i = fallbackReadings.size() - 1; i >= 0 && results.size() < safeLimit; i--) {
                    SensorReading reading = fallbackReadings.get(i);
                    if (sensorId == null || reading.sensorId().equals(sensorId)) {
                        results.add(reading);
                    }
                }
                Collections.reverse(results);
                return results;
            }

            String querySql = sensorId == null
                    ? """
                      SELECT sensor_id, timestamp, status, coord_x, coord_y,
                             ambient_temp, humidity_perc, battery_perc
                      FROM sensor_readings
                      ORDER BY id DESC
                      LIMIT ?;
                      """
                    : """
                      SELECT sensor_id, timestamp, status, coord_x, coord_y,
                             ambient_temp, humidity_perc, battery_perc
                      FROM sensor_readings
                      WHERE sensor_id = ?
                      ORDER BY id DESC
                      LIMIT ?;
                      """;

            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(querySql)) {

                int paramIndex = 1;
                if (sensorId != null) {
                    pstmt.setString(paramIndex++, sensorId);
                }
                pstmt.setInt(paramIndex, safeLimit);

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
     * Returns the distinct sensor IDs that have at least one stored reading.
     */
    public List<String> getSensorIds() {
        synchronized (dbLock) {
            if (!sqliteAvailable) {
                Set<String> ids = new TreeSet<>();
                for (SensorReading reading : fallbackReadings) {
                    ids.add(reading.sensorId());
                }
                return new ArrayList<>(ids);
            }

            List<String> ids = new ArrayList<>();
            String querySql = "SELECT DISTINCT sensor_id FROM sensor_readings ORDER BY sensor_id;";
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(querySql);
                 ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString("sensor_id"));
                }
            } catch (SQLException e) {
                System.err.println("[DB] Failed to query sensor IDs: " + e.getMessage());
            }
            return ids;
        }
    }

    /**
     * Returns the latest recorded alert messages for the GUI alert panel.
     */
    public List<String> getRecentAlerts(int limit) {
        int safeLimit = Math.max(0, limit);
        List<String> alerts = new ArrayList<>();
        if (safeLimit == 0) {
            return alerts;
        }

        synchronized (dbLock) {
            if (!sqliteAvailable) {
                for (int i = fallbackAlerts.size() - 1; i >= 0 && alerts.size() < safeLimit; i--) {
                    alerts.add(fallbackAlerts.get(i));
                }
                return alerts;
            }

            String querySql = "SELECT sensor_id, timestamp, alert_message FROM alerts ORDER BY id DESC LIMIT ?;";
            try (Connection conn = DriverManager.getConnection(jdbcUrl);
                 PreparedStatement pstmt = conn.prepareStatement(querySql)) {

                pstmt.setInt(1, safeLimit);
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
