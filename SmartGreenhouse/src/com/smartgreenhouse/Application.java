
package com.smartgreenhouse;

import com.smartgreenhouse.gui.DashboardFrame;
import com.smartgreenhouse.network.TCPServer;
import com.smartgreenhouse.simulator.Sensor;
import javax.swing.SwingUtilities;

public class Application {

    public static void main(String[] args) {

        SwingUtilities.invokeLater(() -> {

            DashboardFrame dashboard = new DashboardFrame();

            dashboard.setVisible(true);
            TCPServer server = new TCPServer(8080, null,dashboard);

            Thread serverThread = new Thread(server::start);
            serverThread.setDaemon(true);
            serverThread.start();
            
            Sensor sensor1 = new Sensor(100, 100, 24.0);
            Sensor sensor2 = new Sensor(250, 180, 26.0);
            Sensor sensor3 = new Sensor(400, 150, 22.0);

            new Thread(sensor1, "Sensor-1").start();
            new Thread(sensor2, "Sensor-2").start();
            new Thread(sensor3, "Sensor-3").start();
        });
    }
}
