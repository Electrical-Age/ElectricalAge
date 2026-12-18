package mods.eln.api;

/**
 * Readings formatted as EA's own meters, Jade lines and tooltips show them, for other mods' GUIs and tooltips: three
 * significant digits, a space, then the unit with its SI prefix (µ to M), no padding: "230 V", "1.50 kW", "-3.20 mA",
 * "0 V" under a microunit (Baughn 2026-12-18: a space between number and unit everywhere). The number is EA's (the
 * multimeter's), in the default locale as EA's own text is.
 */
public final class Meters {
    private Meters() {
    }

    /** "230 V". */
    public static String volts(double volts) {
        return of(volts, "V");
    }

    /** "1.50 A". */
    public static String amps(double amps) {
        return of(amps, "A");
    }

    /** "1.50 kW". */
    public static String watts(double watts) {
        return of(watts, "W");
    }

    /** "12.0 kJ". */
    public static String joules(double joules) {
        return of(joules, "J");
    }

    /** "10.0 Ω". */
    public static String ohms(double ohms) {
        return of(ohms, "Ω");
    }

    /** A temperature, or a difference of temperatures, in kelvin: "30.0 K". */
    public static String kelvin(double kelvin) {
        return of(kelvin, "K");
    }

    /**
     * A temperature in degrees Celsius (as MachineView.celsius()): "85.0 °C". Under a degree it has two decimals and no
     * prefix ("0.12 °C", not "122 m°C": nobody reads milli-degrees Celsius), and "0 °C" under 0.005.
     */
    public static String celsius(double celsius) {
        double abs = Math.abs(celsius);
        if (abs < 0.005) return "0 °C";
        return abs < 0.999 ? String.format("%1.2f", celsius) + " °C" : of(celsius, "°C");
    }

    /**
     * A reading in a unit with no method here, as the others: "1.50 kHz", "-3.20 mF", "0 Pa". The SI prefix goes with
     * the unit, after the space; an empty unit gives the bare number.
     */
    public static String of(double value, String unit) {
        String n = number(value);
        if (unit.isEmpty()) return n;
        char last = n.charAt(n.length() - 1);
        boolean prefixed = last == 'µ' || last == 'm' || last == 'k' || last == 'M';
        if (unit.startsWith(" ")) unit = unit.substring(1);
        return prefixed ? n.substring(0, n.length() - 1) + " " + last + unit : n + " " + unit;
    }

    /**
     * The number alone, as EA's meters show it, with its SI prefix (µ to M) attached: "1.50k", "-3.20m", "0" under a
     * microunit. For a gain or a ratio; a reading with a unit goes through of(value, unit), which puts the prefix after
     * the space ("1.50 kW", not "1.50k W").
     */
    public static String number(double value) {
        double abs = Math.abs(value);
        if (abs < 0.000001) return "0";
        if (abs < 0.00000999) return String.format("%1.2fµ", value * 1e6);
        if (abs < 0.0000999) return String.format("%2.1fµ", value * 1e6);
        if (abs < 0.000999) return String.format("%3.0fµ", value * 1e6);
        if (abs < 0.00999) return String.format("%1.2fm", value * 1000);
        if (abs < 0.0999) return String.format("%2.1fm", value * 1000);
        if (abs < 0.999) return String.format("%3.0fm", value * 1000);
        if (abs < 9.99) return String.format("%1.2f", value);
        if (abs < 99.9) return String.format("%2.1f", value);
        if (abs < 999) return String.format("%3.0f", value);
        if (abs < 9999) return String.format("%1.2fk", value / 1000.0);
        if (abs < 99999) return String.format("%2.1fk", value / 1000.0);
        if (abs < 999999) return String.format("%3.0fk", value / 1000.0);
        if (abs < 9999999) return String.format("%1.2fM", value / 1e6);
        if (abs < 99999999) return String.format("%2.1fM", value / 1e6);
        return String.format("%3.0fM", value / 1e6);
    }
}
