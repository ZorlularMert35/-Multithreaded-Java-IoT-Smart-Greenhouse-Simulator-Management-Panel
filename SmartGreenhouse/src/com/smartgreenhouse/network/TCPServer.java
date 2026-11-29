package com.smartgreenhouse.network;

import com.smartgreenhouse.database.DatabaseManager;
import com.smartgreenhouse.model.SensorReading;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multithreaded TCP server accepting concurrent sensor connections.
 * Parses wire protocol packets, persists readings to SQLite, and notifies the GUI.
 */
public class TCPServer {
    private static final int DEFAULT_PORT = 8080;
    private static final int SOCKET_TIMEOUT_MS = 15_000;

    private final int port;
    private final DatabaseManager databaseManager;
    private final SensorDataListener dataListener;
    private final Map<String, Long> lastSeenMap = new ConcurrentHashMap<>();

    private final ExecutorService clientWorkers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "sensor-client-worker");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean running = false;
    private ServerSocket serverSocket;

    public TCPServer(int port, DatabaseManager databaseManager, SensorDataListener dataListener) {
        this.port = port;
        this.databaseManager = databaseManager;
        this.dataListener = dataListener;
    }

    public TCPServer(DatabaseManager databaseManager, SensorDataListener dataListener) {
        this(DEFAULT_PORT, databaseManager, dataListener);
    }

    public void start() {
        running = true;
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop));

        try (ServerSocket welcomeSocket = new ServerSocket(port)) {
            this.serverSocket = welcomeSocket;
            System.out.println("[SERVER] SmartGreenhouse TCP Server listening on port " + port);

            while (running && !Thread.currentThread().isInterrupted()) {
                Socket connectionSocket = welcomeSocket.accept();
                clientWorkers.submit(() -> handleClient(connectionSocket));
            }
        } catch (IOException e) {
            if (running) {
                System.err.println("[SERVER] Server socket error: " + e.getMessage());
            }
        } finally {
            stop();
        }
    }

    private void handleClient(Socket client) {
        String remoteAddress = client.getRemoteSocketAddress().toString();
        String connectedSensorId = null;
        System.out.println("[SERVER] Sensor connected: " + remoteAddress);

        try (Socket socket = client;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            socket.setSoTimeout(SOCKET_TIMEOUT_MS);

            String rawLine;
            while ((rawLine = in.readLine()) != null) {
                rawLine = rawLine.trim();
                if (rawLine.isEmpty()) {
                    continue;
                }

                if (rawLine.startsWith("DATA|")) {
                    SensorReading reading = SensorReading.fromWireFormat(rawLine);
                    connectedSensorId = reading.sensorId();

                    lastSeenMap.put(connectedSensorId, System.currentTimeMillis());

                    if (databaseManager != null) {
                        databaseManager.insertReading(reading);
                    }

                    if (dataListener != null) {
                        dataListener.onNewReading(reading);
                    }

                    out.println("ACK|" + connectedSensorId + "|" + reading.timestamp());

                } else if (rawLine.startsWith("PING|")) {
                    String[] parts = rawLine.split("\\|");
                    if (parts.length >= 2) {
                        connectedSensorId = parts[1];
                        lastSeenMap.put(connectedSensorId, System.currentTimeMillis());
                        out.println("PONG|" + connectedSensorId);
                    }
                } else {
                    System.err.println("[SERVER] Unknown packet from " + remoteAddress + ": " + rawLine);
                }
            }

            System.out.println("[SERVER] Sensor disconnected cleanly: " +
                    (connectedSensorId != null ? connectedSensorId : remoteAddress));

        } catch (SocketTimeoutException e) {
            System.err.println("[SERVER] Sensor heartbeat timeout: " +
                    (connectedSensorId != null ? connectedSensorId : remoteAddress));
        } catch (IllegalArgumentException e) {
            System.err.println("[SERVER] Malformed packet from " + remoteAddress + ": " + e.getMessage());
        } catch (IOException e) {
            System.err.println("[SERVER] Connection lost with " +
                    (connectedSensorId != null ? connectedSensorId : remoteAddress) + ": " + e.getMessage());
        } finally {
            if (connectedSensorId != null) {
                lastSeenMap.remove(connectedSensorId);
                if (dataListener != null) {
                    dataListener.onSensorDisconnected(connectedSensorId);
                }
            }
        }
    }

    public void stop() {
        running = false;
        clientWorkers.shutdownNow();
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            System.err.println("[SERVER] Error closing server socket: " + e.getMessage());
        }
    }

    public Map<String, Long> getActiveSensors() {
        return Map.copyOf(lastSeenMap);
    }

    // Standalone test entry point before GUI integration
    public static void main(String[] args) {
        TCPServer server = new TCPServer(null, new SensorDataListener() {
            @Override
            public void onNewReading(SensorReading reading) {
                System.out.println("[TELEMETRY] " + reading.toLogLine());
            }

            @Override
            public void onSensorDisconnected(String sensorId) {
                System.out.println("[ALERT] Sensor offline: " + sensorId);
            }
        });
        server.start();
    }
}