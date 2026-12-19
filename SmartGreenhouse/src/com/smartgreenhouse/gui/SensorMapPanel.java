package com.smartgreenhouse.gui;

import com.smartgreenhouse.simulator.HeatHumidityMap;
import com.smartgreenhouse.simulator.Sensor;
import com.smartgreenhouse.model.SensorReading;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class SensorMapPanel extends JPanel {

    /** Display modes for the interactive map. */
    public enum MapMode {
        SENSORS("Sensors"),
        HEAT_MAP("Heat Map"),
        HUMIDITY_MAP("Humidity Map");

        private final String label;

        MapMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Minimum distance (in world units) that two sensors must keep between each other.
     * This prevents two sensors from sharing a coordinate or overlapping on the map.
     */
    public static final double MIN_SENSOR_SEPARATION = 25.0;

    private final List<Sensor> sensors;

    private final Map<String, SensorReading> latestReadings =
            new HashMap<>();

    private final Set<String> offlineSensors = new HashSet<>();

    private final MapCanvas canvas;

    private MapMode mapMode = MapMode.SENSORS;

    private BufferedImage fieldImage;
    private MapMode fieldImageMode;
    private int fieldImageWidth;
    private int fieldImageHeight;

    private Sensor draggedSensor;

    private static final double WORLD_WIDTH = HeatHumidityMap.WORLD_WIDTH;
    private static final double WORLD_HEIGHT = HeatHumidityMap.WORLD_HEIGHT;

    private static final double MIN_LAT = 0.0;
    private static final double MAX_LAT = 0.001;

    private static final double MIN_LON = 0.0;
    private static final double MAX_LON = 0.001;

    private static final int SENSOR_RADIUS = 15;

    private static final Color[] HEAT_STOPS = {
            new Color(48, 72, 190),
            new Color(57, 170, 214),
            new Color(116, 205, 112),
            new Color(250, 205, 62),
            new Color(226, 64, 42)
    };

    private static final Color[] HUMIDITY_STOPS = {
            new Color(214, 170, 110),
            new Color(235, 222, 130),
            new Color(98, 192, 124),
            new Color(45, 132, 205),
            new Color(30, 72, 170)
    };

    public SensorMapPanel(List<Sensor> sensors) {

        this.sensors = sensors;

        setLayout(new BorderLayout());
        setBackground(new Color(240, 245, 238));
        setPreferredSize(new Dimension(900, 560));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        controls.setOpaque(false);

        JLabel heatingLabel = new JLabel("Greenhouse heating (°C):");
        heatingLabel.setFont(new Font("Arial", Font.BOLD, 12));
        controls.add(heatingLabel);

        JSpinner heatingSpinner = new JSpinner(
                new SpinnerNumberModel(0.0, 0.0, 15.0, 1.0));
        heatingSpinner.setFont(new Font("Arial", Font.PLAIN, 12));
        heatingSpinner.setPreferredSize(new Dimension(60, 26));
        heatingSpinner.addChangeListener(e ->
                setGreenhouseTemperatureOffset((Double) heatingSpinner.getValue()));
        controls.add(heatingSpinner);

        ButtonGroup modeGroup = new ButtonGroup();
        for (MapMode mode : MapMode.values()) {
            JToggleButton button = new JToggleButton(mode.toString());
            button.setFocusPainted(false);
            button.setFont(new Font("Arial", Font.PLAIN, 12));
            if (mode == mapMode) {
                button.setSelected(true);
            }
            button.addActionListener(e -> {
                mapMode = mode;
                repaintMap();
            });
            modeGroup.add(button);
            controls.add(button);
        }
        add(controls, BorderLayout.NORTH);

        canvas = new MapCanvas();
        add(canvas, BorderLayout.CENTER);
    }

    private class MapCanvas extends JPanel {

        MapCanvas() {
            setBackground(new Color(240, 245, 238));
            setPreferredSize(new Dimension(900, 520));

            addMouseListener(new MouseAdapter() {

                @Override
                public void mousePressed(MouseEvent e) {

                    draggedSensor = findSensorAt(e.getX(), e.getY());

                    if (draggedSensor != null) {
                        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {

                    draggedSensor = null;

                    setCursor(Cursor.getDefaultCursor());
                }
            });

            addMouseMotionListener(new MouseMotionAdapter() {

                @Override
                public void mouseDragged(MouseEvent e) {

                    if (draggedSensor != null) {

                        double x = screenToWorldX(e.getX());
                        double y = screenToWorldY(e.getY());

                        // Only move the sensor when the target position is free.
                        tryMoveSensor(draggedSensor, x, y);
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);

            Graphics2D g2 = (Graphics2D) g.create();

            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            drawTitle(g2);
            drawGreenhouse(g2);
            drawSensors(g2);

            g2.dispose();
        }
    }

    private void repaintMap() {
        if (canvas != null) {
            canvas.repaint();
        } else {
            repaint();
        }
    }

    private Rectangle getMapBounds() {

        int width = canvas != null ? canvas.getWidth() : getWidth();
        int height = canvas != null ? canvas.getHeight() : getHeight();

        return new Rectangle(
                60,
                65,
                Math.max(1, width - 120),
                Math.max(1, height - 125)
        );
    }

    private int worldToScreenX(double x) {

        Rectangle bounds = getMapBounds();

        return bounds.x + (int) (x / WORLD_WIDTH * bounds.width);
    }

    private int worldToScreenY(double y) {

        Rectangle bounds = getMapBounds();

        return bounds.y + (int) (y / WORLD_HEIGHT * bounds.height);
    }

    private double screenToWorldX(int x) {

        Rectangle bounds = getMapBounds();

        double value = (double) (x - bounds.x) / bounds.width * WORLD_WIDTH;

        return Math.max(0, Math.min(WORLD_WIDTH, value));
    }

    private double screenToWorldY(int y) {

        Rectangle bounds = getMapBounds();

        double value = (double) (y - bounds.y) / bounds.height * WORLD_HEIGHT;

        return Math.max(0, Math.min(WORLD_HEIGHT, value));
    }

    private Sensor findSensorAt(int x, int y) {

        for (Sensor sensor : sensors) {

            int sensorX = worldToScreenX(sensor.getCoordinateX());

            int sensorY = worldToScreenY(sensor.getCoordinateY());

            double distance = Math.hypot(x - sensorX, y - sensorY);

            if (distance <= SENSOR_RADIUS + 8) {
                return sensor;
            }
        }

        return null;
    }

    /**
     * Checks whether the given world coordinate is at least
     * {@link #MIN_SENSOR_SEPARATION} world units away from every other sensor.
     */
    public boolean isPositionFree(Sensor movingSensor, double worldX, double worldY) {
        for (Sensor other : sensors) {
            if (other == movingSensor) {
                continue;
            }
            double dx = other.getCoordinateX() - worldX;
            double dy = other.getCoordinateY() - worldY;
            if (Math.hypot(dx, dy) < MIN_SENSOR_SEPARATION) {
                return false;
            }
        }
        return true;
    }

    /**
     * Attempts to move the given sensor to the requested world coordinate.
     * The position is clamped to the greenhouse bounds and rejected if it would
     * collide with another sensor (including sharing the exact same coordinate).
     * Moving a sensor re-samples its temperature and humidity from the greenhouse
     * environmental maps.
     *
     * @return true if the sensor was moved, false if the position was occupied
     */
    public boolean tryMoveSensor(Sensor sensor, double worldX, double worldY) {
        double clampedX = HeatHumidityMap.clamp(worldX, 0, WORLD_WIDTH);
        double clampedY = HeatHumidityMap.clamp(worldY, 0, WORLD_HEIGHT);

        if (!isPositionFree(sensor, clampedX, clampedY)) {
            return false;
        }

        sensor.updateCoordinates(clampedX, clampedY);
        repaintMap();
        return true;
    }

    public MapMode getMapMode() {
        return mapMode;
    }

    public void setMapMode(MapMode mode) {
        if (mode != null) {
            this.mapMode = mode;
            repaintMap();
        }
    }

    /**
     * Applies a greenhouse-wide temperature increase to the heat map and hands the
     * new ambient temperature at each sensor's position to that sensor's thermal
     * inertia engine, so every active sensor gradually detects the change.
     *
     * @param offsetCelsius temperature increase in degrees Celsius
     */
    public void setGreenhouseTemperatureOffset(double offsetCelsius) {
        HeatHumidityMap.setTemperatureOffset(offsetCelsius);
        fieldImage = null;

        for (Sensor sensor : sensors) {
            if (sensor.isRunning()) {
                double target = HeatHumidityMap.temperatureAt(
                        sensor.getCoordinateX(), sensor.getCoordinateY());
                sensor.startInertiaEngine(target);
            }
        }

        repaintMap();
    }

    public void updateReading(SensorReading reading) {

        latestReadings.put(reading.sensorId(), reading);

        offlineSensors.remove(reading.sensorId());

        repaintMap();
    }

    public void markOffline(String sensorId) {

        offlineSensors.add(sensorId);

        repaintMap();
    }

    private void drawTitle(Graphics2D g2) {

        g2.setColor(new Color(40, 65, 45));

        g2.setFont(new Font("Arial", Font.BOLD, 21));

        g2.drawString("INTERACTIVE GREENHOUSE MAP", 60, 30);

        if (mapMode == MapMode.HEAT_MAP) {
            g2.setFont(new Font("Arial", Font.PLAIN, 13));
            g2.setColor(new Color(150, 55, 35));
            double offset = HeatHumidityMap.getTemperatureOffset();
            String subtitle = offset > 0.0
                    ? String.format("Heat Map — Temperature (°C)  |  Heating: +%.1f°C", offset)
                    : "Heat Map — Temperature (°C)";
            g2.drawString(subtitle, 60, 50);
        } else if (mapMode == MapMode.HUMIDITY_MAP) {
            g2.setFont(new Font("Arial", Font.PLAIN, 13));
            g2.setColor(new Color(35, 85, 150));
            g2.drawString("Humidity Map — Relative Humidity (%)", 60, 50);
        }
    }

    private void drawGreenhouse(Graphics2D g2) {

        Rectangle bounds = getMapBounds();

        RoundRectangle2D mapShape = new RoundRectangle2D.Double(
                bounds.x, bounds.y, bounds.width, bounds.height, 20, 20);

        if (mapMode == MapMode.SENSORS) {
            g2.setColor(new Color(222, 237, 216));
            g2.fill(mapShape);
        } else {
            BufferedImage image = getFieldImage(bounds.width, bounds.height);
            if (image != null) {
                Shape previousClip = g2.getClip();
                g2.clip(mapShape);
                g2.drawImage(image, bounds.x, bounds.y, bounds.width, bounds.height, null);
                g2.setClip(previousClip);
            }
        }

        g2.setColor(new Color(90, 125, 85));
        g2.setStroke(new BasicStroke(2));
        g2.draw(mapShape);

        if (mapMode == MapMode.SENSORS) {
            g2.setColor(new Color(190, 210, 185));
        } else {
            g2.setColor(new Color(255, 255, 255, 110));
        }
        g2.setStroke(new BasicStroke(1));

        for (int i = 1; i < 5; i++) {

            int x = bounds.x + i * bounds.width / 5;

            g2.drawLine(
                    x,
                    bounds.y,
                    x,
                    bounds.y + bounds.height
            );
        }

        for (int i = 1; i < 3; i++) {

            int y = bounds.y + i * bounds.height / 3;

            g2.drawLine(
                    bounds.x,
                    y,
                    bounds.x + bounds.width,
                    y
            );
        }

        if (mapMode != MapMode.SENSORS) {
            drawLegend(g2, bounds);
        }

        g2.setFont(new Font("Arial", Font.PLAIN, 11));

        g2.setColor(Color.DARK_GRAY);

        g2.drawString("X: 0", bounds.x, bounds.y + bounds.height + 20);

        g2.drawString("X: 500", bounds.x + bounds.width - 40, bounds.y + bounds.height + 20);

        g2.drawString("Y: 0", 20, bounds.y);

        g2.drawString("Y: 300", 15, bounds.y + bounds.height);
    }

    private BufferedImage getFieldImage(int width, int height) {
        if (width <= 0 || height <= 0 || mapMode == MapMode.SENSORS) {
            return null;
        }
        if (fieldImage != null
                && fieldImageMode == mapMode
                && fieldImageWidth == width
                && fieldImageHeight == height) {
            return fieldImage;
        }

        // Compute the field at a reduced resolution, then scale it to the map bounds.
        int sampleWidth = Math.max(1, width / 3);
        int sampleHeight = Math.max(1, height / 3);
        BufferedImage image = new BufferedImage(sampleWidth, sampleHeight, BufferedImage.TYPE_INT_RGB);
        boolean heat = mapMode == MapMode.HEAT_MAP;
        Color[] stops = heat ? HEAT_STOPS : HUMIDITY_STOPS;
        double min = heat ? HeatHumidityMap.MIN_TEMPERATURE : HeatHumidityMap.MIN_HUMIDITY;
        double max = heat ? HeatHumidityMap.MAX_TEMPERATURE : HeatHumidityMap.MAX_HUMIDITY;

        for (int py = 0; py < sampleHeight; py++) {
            double worldY = (py + 0.5) / sampleHeight * WORLD_HEIGHT;
            for (int px = 0; px < sampleWidth; px++) {
                double worldX = (px + 0.5) / sampleWidth * WORLD_WIDTH;
                double value = heat
                        ? HeatHumidityMap.temperatureAt(worldX, worldY)
                        : HeatHumidityMap.humidityAt(worldX, worldY);
                double t = (value - min) / (max - min);
                image.setRGB(px, py, colorAt(stops, t).getRGB());
            }
        }

        fieldImage = image;
        fieldImageMode = mapMode;
        fieldImageWidth = width;
        fieldImageHeight = height;
        return image;
    }

    private static Color colorAt(Color[] stops, double t) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        double scaled = clamped * (stops.length - 1);
        int index = (int) Math.floor(scaled);
        if (index >= stops.length - 1) {
            return stops[stops.length - 1];
        }
        double fraction = scaled - index;
        Color a = stops[index];
        Color b = stops[index + 1];
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * fraction),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * fraction),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * fraction)
        );
    }

    private void drawLegend(Graphics2D g2, Rectangle bounds) {
        int legendWidth = 190;
        int legendHeight = 42;
        int x = bounds.x + bounds.width - legendWidth - 10;
        int y = bounds.y + 10;

        g2.setColor(new Color(255, 255, 255, 215));
        g2.fillRoundRect(x, y, legendWidth, legendHeight, 10, 10);
        g2.setColor(new Color(90, 125, 85));
        g2.drawRoundRect(x, y, legendWidth, legendHeight, 10, 10);

        boolean heat = mapMode == MapMode.HEAT_MAP;
        Color[] stops = heat ? HEAT_STOPS : HUMIDITY_STOPS;
        double min = heat ? HeatHumidityMap.MIN_TEMPERATURE : HeatHumidityMap.MIN_HUMIDITY;
        double max = heat ? HeatHumidityMap.MAX_TEMPERATURE : HeatHumidityMap.MAX_HUMIDITY;

        g2.setFont(new Font("Arial", Font.BOLD, 10));
        g2.setColor(new Color(40, 65, 45));
        g2.drawString(heat ? "Temperature (°C)" : "Humidity (%)", x + 10, y + 14);

        int barX = x + 10;
        int barY = y + 20;
        int barWidth = legendWidth - 20;
        int barHeight = 9;
        for (int i = 0; i < barWidth; i++) {
            double t = (double) i / Math.max(1, barWidth - 1);
            g2.setColor(colorAt(stops, t));
            g2.drawLine(barX + i, barY, barX + i, barY + barHeight);
        }
        g2.setColor(new Color(90, 125, 85));
        g2.drawRect(barX, barY, barWidth, barHeight);

        g2.setFont(new Font("Arial", Font.PLAIN, 9));
        g2.setColor(Color.DARK_GRAY);
        g2.drawString(String.format("%.0f", min), barX, y + 39);
        String maxLabel = String.format("%.0f", max);
        g2.drawString(maxLabel, barX + barWidth - g2.getFontMetrics().stringWidth(maxLabel), y + 39);
    }

    private void drawSensors(Graphics2D g2) {

        for (Sensor sensor : sensors) {

            int x = worldToScreenX(sensor.getCoordinateX());

            int y = worldToScreenY(sensor.getCoordinateY());

            boolean offline = offlineSensors.contains(sensor.getId());

            if (offline) {
                g2.setColor(Color.GRAY);
            } else {
                g2.setColor(new Color(35, 145, 75));
            }

            g2.fillOval(
                    x - SENSOR_RADIUS,
                    y - SENSOR_RADIUS,
                    SENSOR_RADIUS * 2,
                    SENSOR_RADIUS * 2
            );

            g2.setColor(Color.WHITE);

            g2.setStroke(new BasicStroke(2));

            g2.drawOval(
                    x - SENSOR_RADIUS,
                    y - SENSOR_RADIUS,
                    SENSOR_RADIUS * 2,
                    SENSOR_RADIUS * 2
            );

            g2.setFont(new Font("Arial", Font.BOLD, 12));

            g2.setColor(Color.BLACK);

            g2.drawString(sensor.getId(), x - 25, y - 23);

            SensorReading reading =
                    latestReadings.get(sensor.getId());

            if (reading != null) {

                g2.setFont(new Font("Arial", Font.PLAIN, 11));

                String info = String.format(
                        "T: %.1f°C | H: %.1f%%",
                        reading.ambientTemp(),
                        reading.humidityPerc()
                );

                g2.drawString(info, x - 35, y + 30);
            }

            double latitude =
                    MAX_LAT -
                    (sensor.getCoordinateY() / WORLD_HEIGHT) *
                    (MAX_LAT - MIN_LAT);

            double longitude =
                    MIN_LON +
                    (sensor.getCoordinateX() / WORLD_WIDTH) *
                    (MAX_LON - MIN_LON);

            g2.setFont(new Font("Arial", Font.PLAIN, 10));

            g2.setColor(new Color(65, 75, 65));

            g2.drawString(String.format("Lat: %.6f Lon: %.6f", latitude, longitude), x - 48, y + 44);
        }
    }
}
