package com.smartgreenhouse.network;

import com.smartgreenhouse.model.SensorReading;
 /**
  * Observer interface decoupling the TCP server from the Swing GUI layer.*/
public interface SensorDataListener {
    void onNewReading(SensorReading reading);
    void onSensorDisconnected(String sensorId);
}