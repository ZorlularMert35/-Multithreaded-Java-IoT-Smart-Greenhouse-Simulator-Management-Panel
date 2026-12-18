package com.smartgreenhouse.gui;

import com.smartgreenhouse.database.DatabaseManager;
import com.smartgreenhouse.model.SensorReading;
import com.smartgreenhouse.simulator.Sensor;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Swing panel that queries the {@link DatabaseManager} for historical sensor readings
 * and displays them in a table together with a temperature/humidity trend chart.
 */
public class HistoryPanel extends JPanel {

    public static final String ALL_SENSORS = "All Sensors";
    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    private final DatabaseManager databaseManager;
    private final List<Sensor> sensors;

    private final DefaultComboBoxModel<String> sensorModel = new DefaultComboBoxModel<>();
    private final JComboBox<String> sensorCombo;
    private final JSpinner limitSpinner;
    private final JButton queryButton;
    private final JLabel statusLabel;
    private final DefaultTableModel tableModel;
    private final JTable historyTable;
    private final HistoryChartPanel chartPanel;

    public HistoryPanel(DatabaseManager databaseManager, List<Sensor> sensors) {
        this.databaseManager = databaseManager != null ? databaseManager : new DatabaseManager();
        this.sensors = sensors;

        setLayout(new BorderLayout(10, 10));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setBackground(new Color(240, 245, 238));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        controls.setOpaque(false);

        JLabel sensorLabel = new JLabel("Sensor:");
        sensorLabel.setFont(new Font("Arial", Font.BOLD, 13));
        sensorCombo = new JComboBox<>(sensorModel);
        sensorCombo.setPreferredSize(new Dimension(150, 28));

        JLabel limitLabel = new JLabel("Max readings:");
        limitLabel.setFont(new Font("Arial", Font.BOLD, 13));
        limitSpinner = new JSpinner(new SpinnerNumberModel(200, 1, 10000, 50));
        limitSpinner.setPreferredSize(new Dimension(85, 28));

        queryButton = new JButton("Query History");
        queryButton.setFont(new Font("Arial", Font.BOLD, 13));
        queryButton.setFocusPainted(false);
        queryButton.addActionListener(e -> queryHistory());

        statusLabel = new JLabel("Click \"Query History\" to load readings from the database.");
        statusLabel.setFont(new Font("Arial", Font.PLAIN, 12));

        controls.add(sensorLabel);
        controls.add(sensorCombo);
        controls.add(limitLabel);
        controls.add(limitSpinner);
        controls.add(queryButton);
        controls.add(statusLabel);

        String[] columns = {
                "Timestamp",
                "Sensor ID",
                "Status",
                "X",
                "Y",
                "Temperature (°C)",
                "Humidity (%)",
                "Battery (%)"
        };
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        historyTable = new JTable(tableModel);
        historyTable.setRowHeight(26);
        historyTable.setFont(new Font("Arial", Font.PLAIN, 12));
        historyTable.setAutoCreateRowSorter(true);
        historyTable.getTableHeader().setFont(new Font("Arial", Font.BOLD, 12));
        historyTable.setFillsViewportHeight(true);

        JScrollPane tableScroll = new JScrollPane(historyTable);
        tableScroll.setBorder(BorderFactory.createLineBorder(new Color(170, 195, 165)));

        chartPanel = new HistoryChartPanel();
        chartPanel.setPreferredSize(new Dimension(800, 180));

        JSplitPane splitPane = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT, tableScroll, chartPanel);
        splitPane.setResizeWeight(0.67);
        splitPane.setBorder(null);
        splitPane.setOpaque(false);

        add(controls, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);

        refreshSensorList();
        queryHistory();
    }

    /**
     * Rebuilds the sensor selector from the live sensor list and IDs stored in the database,
     * preserving the current selection when possible.
     */
    public void refreshSensorList() {
        String selected = (String) sensorModel.getSelectedItem();
        Set<String> ids = new TreeSet<>();

        if (sensors != null) {
            for (Sensor sensor : sensors) {
                ids.add(sensor.getId());
            }
        }
        ids.addAll(databaseManager.getSensorIds());

        sensorModel.removeAllElements();
        sensorModel.addElement(ALL_SENSORS);
        for (String id : ids) {
            sensorModel.addElement(id);
        }

        if (selected != null && !ALL_SENSORS.equals(selected) && ids.contains(selected)) {
            sensorCombo.setSelectedItem(selected);
        } else {
            sensorCombo.setSelectedIndex(0);
        }
    }

    /**
     * Refreshes the selector and queries the database for the currently selected sensor.
     */
    public void refresh() {
        refreshSensorList();
        queryHistory();
    }

    /**
     * Queries the database in a background worker for the selected sensor and limit,
     * then updates the table and chart on the Swing event dispatch thread.
     */
    public void queryHistory() {
        final String selected = (String) sensorCombo.getSelectedItem();
        final int limit = ((Number) limitSpinner.getValue()).intValue();

        queryButton.setEnabled(false);
        statusLabel.setText("Querying historical readings...");

        SwingWorker<List<SensorReading>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<SensorReading> doInBackground() {
                if (selected == null || ALL_SENSORS.equals(selected)) {
                    return databaseManager.getRecentReadings(limit);
                }
                return databaseManager.getRecentReadings(selected, limit);
            }

            @Override
            protected void done() {
                try {
                    List<SensorReading> readings = get();
                    displayReadings(readings, selected, limit);
                } catch (Exception e) {
                    statusLabel.setText("History query failed: " + e.getMessage());
                } finally {
                    queryButton.setEnabled(true);
                }
            }
        };
        worker.execute();
    }

    private void displayReadings(List<SensorReading> readings, String selected, int limit) {
        tableModel.setRowCount(0);
        for (SensorReading reading : readings) {
            tableModel.addRow(new Object[]{
                    reading.timestamp().format(DISPLAY_FORMAT),
                    reading.sensorId(),
                    reading.status(),
                    String.format("%.1f", reading.coordinateX()),
                    String.format("%.1f", reading.coordinateY()),
                    String.format("%.2f", reading.ambientTemp()),
                    String.format("%.2f", reading.humidityPerc()),
                    String.format("%.2f", reading.batteryPerc())
            });
        }
        chartPanel.setReadings(readings);
        String scope = (selected == null || ALL_SENSORS.equals(selected)) ? "all sensors" : selected;
        statusLabel.setText(String.format("Showing %d historical reading(s) for %s (limit %d).",
                readings.size(), scope, limit));
    }

    /**
     * Lightweight custom-painted line chart of temperature and humidity over time.
     */
    private static class HistoryChartPanel extends JPanel {

        private List<SensorReading> readings = new ArrayList<>();

        HistoryChartPanel() {
            setBackground(Color.WHITE);
            setBorder(BorderFactory.createLineBorder(new Color(170, 195, 165)));
        }

        void setReadings(List<SensorReading> readings) {
            this.readings = new ArrayList<>(readings);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int width = getWidth();
            int height = getHeight();
            int left = 55;
            int right = 55;
            int top = 28;
            int bottom = 28;
            int plotWidth = Math.max(1, width - left - right);
            int plotHeight = Math.max(1, height - top - bottom);

            g2.setFont(new Font("Arial", Font.BOLD, 12));
            g2.setColor(new Color(40, 65, 45));
            g2.drawString("Historical Trend — Temperature (°C) & Humidity (%)", left, 18);

            // Legend
            g2.setFont(new Font("Arial", Font.PLAIN, 11));
            int legendX = width - 210;
            g2.setColor(new Color(205, 55, 45));
            g2.drawString("— Temperature", legendX, 18);
            g2.setColor(new Color(45, 110, 200));
            g2.drawString("— Humidity", legendX + 95, 18);

            g2.setColor(new Color(225, 232, 224));
            g2.drawRect(left, top, plotWidth, plotHeight);

            if (readings.isEmpty()) {
                g2.setFont(new Font("Arial", Font.PLAIN, 13));
                g2.setColor(Color.GRAY);
                String msg = "No historical readings to display";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg,
                        left + (plotWidth - fm.stringWidth(msg)) / 2,
                        top + plotHeight / 2);
                g2.dispose();
                return;
            }

            double tempMin = Double.POSITIVE_INFINITY;
            double tempMax = Double.NEGATIVE_INFINITY;
            double humMin = Double.POSITIVE_INFINITY;
            double humMax = Double.NEGATIVE_INFINITY;
            for (SensorReading r : readings) {
                tempMin = Math.min(tempMin, r.ambientTemp());
                tempMax = Math.max(tempMax, r.ambientTemp());
                humMin = Math.min(humMin, r.humidityPerc());
                humMax = Math.max(humMax, r.humidityPerc());
            }
            if (tempMax - tempMin < 1.0) {
                tempMin -= 1.0;
                tempMax += 1.0;
            }
            if (humMax - humMin < 1.0) {
                humMin -= 1.0;
                humMax += 1.0;
            }

            // Horizontal grid lines and axis labels
            g2.setFont(new Font("Arial", Font.PLAIN, 10));
            int gridLines = 4;
            for (int i = 0; i <= gridLines; i++) {
                int y = top + (int) ((double) i / gridLines * plotHeight);
                g2.setColor(new Color(238, 242, 236));
                g2.drawLine(left + 1, y, left + plotWidth - 1, y);

                double tempVal = tempMax - (tempMax - tempMin) * i / gridLines;
                double humVal = humMax - (humMax - humMin) * i / gridLines;

                g2.setColor(new Color(180, 55, 45));
                String tempLabel = String.format("%.1f", tempVal);
                g2.drawString(tempLabel, left - 8 - g2.getFontMetrics().stringWidth(tempLabel), y + 4);

                g2.setColor(new Color(40, 100, 185));
                String humLabel = String.format("%.1f", humVal);
                g2.drawString(humLabel, left + plotWidth + 8, y + 4);
            }

            // Plot points and lines
            int n = readings.size();
            int prevTempX = -1;
            int prevTempY = -1;
            int prevHumX = -1;
            int prevHumY = -1;

            for (int i = 0; i < n; i++) {
                SensorReading r = readings.get(i);
                int x = n == 1
                        ? left + plotWidth / 2
                        : left + (int) Math.round((double) i / (n - 1) * plotWidth);
                int tempY = top + (int) Math.round((tempMax - r.ambientTemp()) / (tempMax - tempMin) * plotHeight);
                int humY = top + (int) Math.round((humMax - r.humidityPerc()) / (humMax - humMin) * plotHeight);

                if (prevTempX >= 0) {
                    g2.setColor(new Color(205, 55, 45));
                    g2.setStroke(new BasicStroke(2f));
                    g2.drawLine(prevTempX, prevTempY, x, tempY);

                    g2.setColor(new Color(45, 110, 200));
                    g2.drawLine(prevHumX, prevHumY, x, humY);
                }
                prevTempX = x;
                prevTempY = tempY;
                prevHumX = x;
                prevHumY = humY;

                if (n <= 60) {
                    g2.setColor(new Color(205, 55, 45));
                    g2.fillOval(x - 3, tempY - 3, 6, 6);
                    g2.setColor(new Color(45, 110, 200));
                    g2.fillOval(x - 3, humY - 3, 6, 6);
                }
            }

            // Time span labels
            g2.setFont(new Font("Arial", Font.PLAIN, 10));
            g2.setColor(Color.DARK_GRAY);
            String first = readings.get(0).timestamp().format(DISPLAY_FORMAT);
            String last = readings.get(n - 1).timestamp().format(DISPLAY_FORMAT);
            g2.drawString(first, left, top + plotHeight + 16);
            g2.drawString(last,
                    left + plotWidth - g2.getFontMetrics().stringWidth(last),
                    top + plotHeight + 16);

            g2.dispose();
        }
    }
}
