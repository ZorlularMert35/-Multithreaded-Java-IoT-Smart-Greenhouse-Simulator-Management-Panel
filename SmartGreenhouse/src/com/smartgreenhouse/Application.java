
package com.smartgreenhouse;

import com.smartgreenhouse.database.DatabaseManager;
import com.smartgreenhouse.gui.DashboardFrame;
import com.smartgreenhouse.network.TCPServer;
import com.smartgreenhouse.simulator.HeatHumidityMap;
import com.smartgreenhouse.simulator.Sensor;
import javax.swing.SwingUtilities;
import java.util.Arrays;
import java.util.List;

public class Application {

    public static void main(String[] args) {

        SwingUtilities.invokeLater(() -> {
            List<Sensor> sensors = Arrays.asList(
                new Sensor(100, 100, HeatHumidityMap.temperatureAt(100, 100)),
                new Sensor(250, 180, HeatHumidityMap.temperatureAt(250, 180)),
                new Sensor(400, 150, HeatHumidityMap.temperatureAt(400, 150))
            );

            DatabaseManager databaseManager = new DatabaseManager();
            DashboardFrame dashboard = new DashboardFrame(sensors, databaseManager);

            dashboard.setVisible(true);
            TCPServer server = new TCPServer(8080, databaseManager, dashboard);

            Thread serverThread = new Thread(server::start);
            serverThread.setDaemon(true);
            serverThread.start();

            for (Sensor sensor : sensors) {
                new Thread(sensor,sensor.getId()).start();
            }
        });
    }
}
