package com.smartgreenhouse.simulator;

import com.smartgreenhouse.model.SensorReading;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Virtual IoT sensor node running on its own thread.
 * Simulates thermal inertia, transmits wire-format telemetry via PrintWriter,
 * waits for server ACK, and buffers readings locally during network/power outages.
 */
public class Sensor implements Runnable {
    private static final String SERVER_HOST = "localhost";
    private static final int SERVER_PORT = 8080;
    private static final long INERTIA_INTERVAL_MS = 1000;
    private static final long READING_INTERVAL_MS = 1000;
    private static final AtomicInteger ID_SEQUENCE = new AtomicInteger();

    private static final ScheduledExecutorService INERTIA_SCHEDULER =
            Executors.newScheduledThreadPool(4, r -> {
                Thread t = new Thread(r, "temp-inertia");
                t.setDaemon(true);
                return t;
            });

    private final String id = "sensor-" + ID_SEQUENCE.incrementAndGet();
    private final Path outageBufferFile = Path.of("buffer-", id + "_outage.buf");

    protected volatile double temp;
    private volatile double targetTemp;
    private volatile int batteryPerc;
    private volatile double humidityPerc;
    private volatile double coordinateX;
    private volatile double coordinateY;
    private volatile boolean running;
    private volatile boolean simulatedOutage = false;
    private volatile Thread sensorThread;
    private ScheduledFuture<?> inertiaTask;

    public Sensor(double x, double y, double initTemp) {
        this.batteryPerc = 100;
        this.temp = initTemp;
        this.targetTemp = initTemp;
        this.humidityPerc = 50.0;
        this.coordinateX = x;
        this.coordinateY = y;
    }

    public void updateCoordinates(double x, double y) {
        this.coordinateX = x;
        this.coordinateY = y;
    }

    public void updateHumidity(double humidity) {
        this.humidityPerc = humidity;
    }

    public void setSimulatedOutage(boolean outage) {
        this.simulatedOutage = outage;
    }

    public String getId() {
        return id;
    }

    @Override
    public void run() {
        running = true;
        sensorThread = Thread.currentThread();

        while (running && !Thread.currentThread().isInterrupted()) {
            if (simulatedOutage) {
                bufferLocally(snapshot());
                sleepQuietly(READING_INTERVAL_MS);
                continue;
            }

            try (Socket sensorSocket = new Socket(SERVER_HOST, SERVER_PORT);
                 PrintWriter out = new PrintWriter(
                         new OutputStreamWriter(sensorSocket.getOutputStream(), StandardCharsets.UTF_8), true);
                 BufferedReader in = new BufferedReader(
                         new InputStreamReader(sensorSocket.getInputStream(), StandardCharsets.UTF_8))) {

                sensorSocket.setSoTimeout(5000);
                System.out.println("[" + id + "] Connected to server at " + SERVER_HOST + ":" + SERVER_PORT);

                // First flush any buffered readings accumulated during a previous outage
                flushBufferedReadings(out, in);

                while (running && !simulatedOutage && !Thread.currentThread().isInterrupted()) {
                    SensorReading current = snapshot();
                    if (!sendAndAwaitAck(current, out, in)) {
                        bufferLocally(current);
                        break;
                    }
                    sleepQuietly(READING_INTERVAL_MS);
                }

            } catch (IOException e) {
                System.err.println("[" + id + "] Connection failed, buffering locally: " + e.getMessage());
                bufferLocally(snapshot());
                sleepQuietly(READING_INTERVAL_MS);
            }
        }

        stopInertiaEngine();
        sensorThread = null;
    }

    /**
     * Sends a single SensorReading in wire format and waits for the server's ACK line.
     */
    private boolean sendAndAwaitAck(SensorReading reading, PrintWriter out, BufferedReader in) {
        try {
            out.println(reading.toWireFormat());
            if (out.checkError()) {
                return false;
            }
            String response = in.readLine();
            return response != null && response.startsWith("ACK|" + id);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Appends a reading to the local outage buffer file when the server is unreachable.
     */
    private void bufferLocally(SensorReading reading) {
        try {
            if (outageBufferFile.getParent() != null) {
                Files.createDirectories(outageBufferFile.getParent());
            }
            Files.writeString(
                    outageBufferFile,
                    reading.toWireFormat() + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException e) {
            System.err.println("[" + id + "] Failed to write outage buffer: " + e.getMessage());
        }
    }

    /**
     * Replays stored readings from the local buffer file once connection is restored.
     * Deletes the buffer file only after every line has been acknowledged by the server.
     */
    private void flushBufferedReadings(PrintWriter out, BufferedReader in) {
        if (!Files.exists(outageBufferFile)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(outageBufferFile, StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                Files.deleteIfExists(outageBufferFile);
                return;
            }

            System.out.println("[" + id + "] Replaying " + lines.size() + " buffered readings...");
            List<String> remaining = new ArrayList<>();
            boolean connectionHealthy = true;

            for (String line : lines) {
                if (line.isBlank()) {
                    continue;
                }
                if (connectionHealthy) {
                    out.println(line);
                    String ack = in.readLine();
                    if (ack == null || !ack.startsWith("ACK|" + id)) {
                        connectionHealthy = false;
                        remaining.add(line);
                    }
                } else {
                    remaining.add(line);
                }
            }

            if (remaining.isEmpty()) {
                Files.deleteIfExists(outageBufferFile);
                System.out.println("[" + id + "] Outage buffer fully synced and cleared.");
            } else {
                Files.write(outageBufferFile, remaining, StandardCharsets.UTF_8,
                        StandardOpenOption.TRUNCATE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[" + id + "] Error flushing outage buffer: " + e.getMessage());
        }
    }

    private SensorReading snapshot() {
        String status = (temp > 35.0 || temp < 5.0 || batteryPerc < 15) ? "CRITICAL" : "OK";
        return new SensorReading(
                id,
                LocalDateTime.now(),
                status,
                coordinateX,
                coordinateY,
                temp,
                humidityPerc,
                batteryPerc
        );
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void stop() {
        running = false;
        stopInertiaEngine();
        Thread t = sensorThread;
        if (t != null) {
            t.interrupt();
        }
    }

    public void startInertiaEngine(double targetTemp) {
        stopInertiaEngine();
        this.targetTemp = targetTemp;
        inertiaTask = INERTIA_SCHEDULER.scheduleAtFixedRate(
                this::inertiaStep, 0, INERTIA_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void inertiaStep() {
        try {
            temp = temp + 0.1 * (targetTemp - temp);
        } catch (RuntimeException e) {
            System.err.println("Inertia step failed: " + e.getMessage());
        }
    }

    public void stopInertiaEngine() {
        if (inertiaTask != null) {
            inertiaTask.cancel(false);
            inertiaTask = null;
        }
    }
}