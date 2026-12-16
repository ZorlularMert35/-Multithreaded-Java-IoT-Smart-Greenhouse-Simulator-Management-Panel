
package com.smartgreenhouse;

import com.smartgreenhouse.gui.DashboardFrame;
import com.smartgreenhouse.network.TCPServer;
import com.smartgreenhouse.simulator.Sensor;
import javax.swing.SwingUtilities;
import java.util.Arrays;
import java.util.List;

public class Application {

    public static void main(String[] args) {

        SwingUtilities.invokeLater(() -> {
            List<Sensor> sensors = Arrays.asList(
                new Sensor(100, 100, 24.0),
                new Sensor(250, 180, 26.0),
                new Sensor(400, 150, 22.0)
            );

            DashboardFrame dashboard = new DashboardFrame(sensors);

            dashboard.setVisible(true);
            TCPServer server = new TCPServer(8080, null,dashboard);

            Thread serverThread = new Thread(server::start);
            serverThread.setDaemon(true);
            serverThread.start();

            for (Sensor sensor : sensors) {
                new Thread(sensor,sensor.getId()).start();
            }
        });
    }
}
