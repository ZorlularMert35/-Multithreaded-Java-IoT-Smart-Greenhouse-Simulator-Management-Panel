
package com.smartgreenhouse.gui;

import com.smartgreenhouse.simulator.Sensor;
import com.smartgreenhouse.model.SensorReading;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class SensorMapPanel extends JPanel {

    private final List<Sensor> sensors;

    private final Map<String, SensorReading> latestReadings =
            new HashMap<>();

    private final Set<String> offlineSensors = new HashSet<>();

    private Sensor draggedSensor;

    private static final double WORLD_WIDTH = 500.0;
    private static final double WORLD_HEIGHT = 300.0;

    private static final double MIN_LAT = 0.0;
    private static final double MAX_LAT = 0.001;

    private static final double MIN_LON = 0.0;
    private static final double MAX_LON = 0.001;

    private static final int SENSOR_RADIUS = 15;

    public SensorMapPanel(List<Sensor> sensors) {

        this.sensors = sensors;

        setBackground(new Color(240, 245, 238));
        setPreferredSize(new Dimension(900, 550));

        addMouseListener(new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent e) {

                draggedSensor = findSensorAt(e.getX(), e.getY());

                if (draggedSensor != null) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR ));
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

                    draggedSensor.updateCoordinates(x, y);

                    repaint();
                }
            }
        });
    }

    private Rectangle getMapBounds() {

        return new Rectangle(
                60,
                65,
                getWidth() - 120,
                getHeight() - 125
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

        double value = (double) (y - bounds.y) /  bounds.height * WORLD_HEIGHT;

        return Math.max(0, Math.min(WORLD_HEIGHT, value));
    }

    private Sensor findSensorAt(int x, int y) {

        for (Sensor sensor : sensors) {

            int sensorX = worldToScreenX(sensor.getCoordinateX());

            int sensorY = worldToScreenY(sensor.getCoordinateY());

            double distance = Math.hypot(x - sensorX,y - sensorY);

            if (distance <= SENSOR_RADIUS + 8) {
                return sensor;
            }
        }

        return null;
    }

    public void updateReading(SensorReading reading) {

        latestReadings.put(reading.sensorId(), reading);

        offlineSensors.remove(reading.sensorId());

        repaint();
    }

    public void markOffline(String sensorId) {

        offlineSensors.add(sensorId);

        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {

        super.paintComponent(g);

        Graphics2D g2 = (Graphics2D) g.create();

        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);

        drawTitle(g2);
        drawGreenhouse(g2);
        drawSensors(g2);

        g2.dispose();
    }

    private void drawTitle(Graphics2D g2) {

        g2.setColor(new Color(40, 65, 45));

        g2.setFont(new Font("Arial", Font.BOLD, 21));

        g2.drawString("INTERACTIVE GREENHOUSE MAP",60,35);
    }

    private void drawGreenhouse(Graphics2D g2) {

        Rectangle bounds = getMapBounds();

        g2.setColor(new Color(222, 237, 216));

        g2.fillRoundRect(
            bounds.x,
            bounds.y,
            bounds.width,
            bounds.height,
            20,
            20
        );

        g2.setColor(new Color(90, 125, 85));

        g2.setStroke(new BasicStroke(2));

        g2.drawRoundRect(
            bounds.x,
            bounds.y,
            bounds.width,
            bounds.height,
            20,
            20
        );

        g2.setColor(new Color(190, 210, 185));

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

        g2.setFont(new Font("Arial", Font.PLAIN, 11));

        g2.setColor(Color.DARK_GRAY);

        g2.drawString("X: 0", bounds.x, bounds.y + bounds.height + 20);

        g2.drawString("X: 500",bounds.x + bounds.width - 40, bounds.y + bounds.height + 20);

        g2.drawString("Y: 0", 20, bounds.y);

        g2.drawString("Y: 300",15,bounds.y + bounds.height);
    }

    private void drawSensors(Graphics2D g2) {

        for (Sensor sensor : sensors) {

            int x = worldToScreenX(sensor.getCoordinateX() );

            int y = worldToScreenY(sensor.getCoordinateY() );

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

            g2.drawString(sensor.getId(),x - 25, y - 23);

            SensorReading reading =
                    latestReadings.get(sensor.getId());

            if (reading != null) {

                g2.setFont(new Font("Arial", Font.PLAIN, 11));

                String info = String.format(
                    "T: %.1f°C | H: %.1f%%",
                    reading.ambientTemp(),
                    reading.humidityPerc()
                );

                g2.drawString( info,x - 35,y + 30);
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

            g2.drawString(String.format("Lat: %.6f Lon: %.6f", latitude,longitude), x - 48,y + 44 );
        }
    }
}
