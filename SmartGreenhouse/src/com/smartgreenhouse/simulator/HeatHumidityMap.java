package com.smartgreenhouse.simulator;

/**
 * Spatial environmental model of the greenhouse.
 *
 * <p>The greenhouse covers a {@value #WORLD_WIDTH} x {@value #WORLD_HEIGHT} world grid.
 * Temperature and humidity are continuous fields over that grid, built from a gentle
 * background gradient, a few localized microclimate zones (sunny spot, heater,
 * ventilation, irrigation, misting, dry vent) and a small deterministic ripple. Because
 * the fields depend on position, moving a sensor to a different coordinate changes both
 * its temperature and its humidity reading.</p>
 */
public final class HeatHumidityMap {

    public static final double WORLD_WIDTH = 500.0;
    public static final double WORLD_HEIGHT = 300.0;

    /** Colour-scale bounds used by the GUI heat map. */
    public static final double MIN_TEMPERATURE = 12.0;
    public static final double MAX_TEMPERATURE = 38.0;

    /** Colour-scale bounds used by the GUI humidity map. */
    public static final double MIN_HUMIDITY = 15.0;
    public static final double MAX_HUMIDITY = 95.0;

    /** Greenhouse-wide temperature increase (in °C) applied by the GUI heating control. */
    private static volatile double temperatureOffset = 0.0;

    /**
     * private constructor to disable instantiation
     *
     */
    private HeatHumidityMap() {
    }

    /**
     * Sets the greenhouse-wide temperature offset in degrees Celsius. Positive values
     * raise the heat map temperature at every coordinate (clamped to the map range).
     */
    public static void setTemperatureOffset(double offsetCelsius) {
        temperatureOffset = offsetCelsius;
    }

    /**
     * Returns the greenhouse-wide temperature offset in degrees Celsius.
     */
    public static double getTemperatureOffset() {
        return temperatureOffset;
    }

    /**
     * Returns the ambient temperature in degrees Celsius at the given greenhouse coordinate.
     */
    public static double temperatureAt(double x, double y) {
        double cx = clamp(x, 0.0, WORLD_WIDTH);
        double cy = clamp(y, 0.0, WORLD_HEIGHT);

        double background = 19.0 + 0.014 * cx + 0.012 * cy;
        double sunnySpot = 6.5 * gaussian(cx, cy, 105.0, 70.0, 85.0);
        double heater = 3.5 * gaussian(cx, cy, 330.0, 190.0, 60.0);
        double ventCool = -5.0 * gaussian(cx, cy, 420.0, 245.0, 75.0);
        double ripple = 1.2 * Math.sin(cx / 58.0 + 0.4) * Math.cos(cy / 41.0 - 0.3);

        return clamp(background + sunnySpot + heater + ventCool + ripple + temperatureOffset,
                MIN_TEMPERATURE, MAX_TEMPERATURE);
    }

    /**
     * Returns the relative humidity in percent at the given greenhouse coordinate.
     */
    public static double humidityAt(double x, double y) {
        double cx = clamp(x, 0.0, WORLD_WIDTH);
        double cy = clamp(y, 0.0, WORLD_HEIGHT);

        double background = 42.0 + 0.045 * cx - 0.060 * cy;
        double irrigation = 22.0 * gaussian(cx, cy, 375.0, 95.0, 95.0);
        double misting = 10.0 * gaussian(cx, cy, 180.0, 250.0, 60.0);
        double dryVent = -14.0 * gaussian(cx, cy, 90.0, 215.0, 80.0);
        double ripple = 2.5 * Math.sin(cx / 47.0 - 0.7) * Math.cos(cy / 36.0 + 0.6);

        return clamp(background + irrigation + misting + dryVent + ripple,
                MIN_HUMIDITY, MAX_HUMIDITY);
    }

    private static double gaussian(double x, double y, double centerX, double centerY, double spread) {
        double dx = (x - centerX) / spread;
        double dy = (y - centerY) / spread;
        return Math.exp(-0.5 * (dx * dx + dy * dy));
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
