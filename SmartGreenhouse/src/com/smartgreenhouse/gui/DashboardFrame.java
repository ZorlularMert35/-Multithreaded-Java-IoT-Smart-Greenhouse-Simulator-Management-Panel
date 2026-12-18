
package com.smartgreenhouse.gui;

import com.smartgreenhouse.database.DatabaseManager;
import com.smartgreenhouse.model.SensorReading;
import com.smartgreenhouse.network.SensorDataListener;
import java.time.format.DateTimeFormatter;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import com.smartgreenhouse.simulator.Sensor;
import java.util.List;

public class DashboardFrame extends JFrame implements SensorDataListener {

    private DefaultTableModel tableModel;
    private JTable sensorTable;
    private JLabel statusLabel;
    private SensorMapPanel sensorMapPanel;
    private HistoryPanel historyPanel;
    private final DatabaseManager databaseManager;
    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    public DashboardFrame(List<Sensor> sensors) {
        this(sensors, new DatabaseManager());
    }

    public DashboardFrame(List<Sensor> sensors, DatabaseManager databaseManager) {
        this.databaseManager = databaseManager != null ? databaseManager : new DatabaseManager();
        setTitle("Smart Greenhouse Dashboard");
        setSize(1100, 650);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        sensorMapPanel = new SensorMapPanel(sensors);
        createUI(sensors);
    }

    private void createUI(List<Sensor> sensors) {

        JPanel mainPanel = new JPanel(new BorderLayout(15, 15));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        JLabel title = new JLabel("SMART GREENHOUSE MONITORING SYSTEM",SwingConstants.CENTER);

        title.setFont(new Font("Arial", Font.BOLD, 24));

        statusLabel = new JLabel("Waiting for sensors...");

        statusLabel.setFont( new Font("Arial", Font.BOLD, 15) );

        String[] columns = {
                "Sensor ID",
                "Status",
                "X Coordinate",
                "Y Coordinate",
                "Temperature (°C)",
                "Humidity (%)",
                "Battery (%)",
                "Last Update"
        };

        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        sensorTable = new JTable(tableModel);

        sensorTable.setRowHeight(35);
        sensorTable.setFont(new Font("Arial", Font.PLAIN, 13));
        javax.swing.table.DefaultTableCellRenderer centerRenderer = new javax.swing.table.DefaultTableCellRenderer();

        centerRenderer.setHorizontalAlignment(SwingConstants.CENTER);

        for (int i = 0; i < sensorTable.getColumnCount(); i++) {
            sensorTable.getColumnModel().getColumn(i).setCellRenderer(centerRenderer);
        }

        ((javax.swing.table.DefaultTableCellRenderer) sensorTable.getTableHeader().getDefaultRenderer()) .setHorizontalAlignment(SwingConstants.CENTER);

        sensorTable.getTableHeader().setFont(new Font("Arial", Font.BOLD, 13));

        sensorTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JScrollPane scrollPane = new JScrollPane(sensorTable);

        mainPanel.add(title, BorderLayout.NORTH);
        mainPanel.add(scrollPane, BorderLayout.CENTER);
        mainPanel.add(statusLabel, BorderLayout.SOUTH);
        JTabbedPane tabs = new JTabbedPane();

        tabs.addTab("Sensor Overview", mainPanel);
        tabs.addTab("Interactive Map", sensorMapPanel);
        historyPanel = new HistoryPanel(databaseManager, sensors);
        tabs.addTab("Historical Readings", historyPanel);
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedComponent() == historyPanel) {
                historyPanel.refresh();
            }
        });

        add(tabs);

        sensorTable.getColumnModel().getColumn(7).setPreferredWidth(170);
    }

    @Override
    public void onNewReading(SensorReading reading) {

        SwingUtilities.invokeLater(() -> {

            String sensorId = reading.sensorId();

            int rowIndex = -1;

            for (int i = 0; i < tableModel.getRowCount(); i++) {

                if (tableModel.getValueAt(i, 0).equals(sensorId)) {
                    rowIndex = i;
                    break;
                }
            }

            Object[] rowData = {
                sensorId,
                reading.status(),
                reading.coordinateX(),
                reading.coordinateY(),
                reading.ambientTemp(),
                reading.humidityPerc(),
                reading.batteryPerc(),
                reading.timestamp().format(DISPLAY_FORMAT)
            };

           if (rowIndex == -1) {
                tableModel.addRow(rowData);
            } else {
                for (int column = 0; column < rowData.length; column++) {
                    tableModel.setValueAt(rowData[column], rowIndex, column);
                }
            }

            tableModel.setRowCount(tableModel.getRowCount());

            java.util.List<Object[]> sortedRows = new java.util.ArrayList<>();

            for (int i = 0; i < tableModel.getRowCount(); i++) {
                Object[] data = new Object[tableModel.getColumnCount()];

                for (int j = 0; j < data.length; j++) {
                    data[j] = tableModel.getValueAt(i, j);
                }

                sortedRows.add(data);
            }

            sortedRows.sort((a, b) -> a[0].toString().compareToIgnoreCase(b[0].toString())
            );

            tableModel.setRowCount(0);

            for (Object[] data : sortedRows) {
                tableModel.addRow(data);
            }

            sensorMapPanel.updateReading(reading);
            updateSensorCount();
        });
    }

    @Override
    public void onSensorDisconnected(String sensorId) {

        SwingUtilities.invokeLater(() -> {

            for (int i = 0; i < tableModel.getRowCount(); i++) {

                if (tableModel.getValueAt(i, 0).equals(sensorId)) {

                    tableModel.setValueAt(
                            "OFFLINE",
                            i,
                            1
                    );

                    break;
                }
            }

            sensorMapPanel.markOffline(sensorId);
            updateSensorCount();
        });
    }

    private void updateSensorCount() {

        int total = tableModel.getRowCount();
        int active = 0;

        for (int i = 0; i < total; i++) {

            if (!tableModel.getValueAt(i, 1).equals("OFFLINE")) {
                active++;
            }
        }

        statusLabel.setText( "Active Sensors: " + active +" | Total Registered Sensors: " + total);
    }
}
