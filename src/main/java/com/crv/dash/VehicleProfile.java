package com.crv.dash;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.view.Display;

import java.io.FileReader;
import java.io.IOException;

/** Honda's model code identifies a vehicle family without reading its VIN. */
final class VehicleProfile {
    private static final String MODEL = "/dev/vehicle_sts/type_of_vehicle_model";

    final String model;
    final boolean civicLayout;

    VehicleProfile(Context context) {
        model = readModel();
        // The CR-V reports TLAA. Civic Alpha uses the narrower fit on other head units,
        // including those where the model code is unavailable.
        civicLayout = !"TLAA".equals(model)
                && UpdateChannel.installed(Updater.installedName(context)) == UpdateChannel.CIVIC_ALPHA;
    }

    static Display cluster(Context context) {
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays.getDisplay(1);
        return display != null && display.isValid() ? display : null;
    }

    static String dimensions(Display display) {
        if (display == null) return "unavailable";
        Point real = new Point();
        Point app = new Point();
        display.getRealSize(real);
        display.getSize(app);
        return real.x + "x" + real.y + " (app " + app.x + "x" + app.y + ", rotation "
                + display.getRotation() * 90 + "°)";
    }

    private static String readModel() {
        try (FileReader reader = new FileReader(MODEL)) {
            char[] chars = new char[8];
            int count = reader.read(chars);
            String code = count > 0 ? new String(chars, 0, count).trim() : "";
            if (code.matches("[A-Z0-9]{4}")) return code;
        } catch (IOException | SecurityException unavailable) {
            // The node is absent on other platforms and may be private on other firmware.
        }
        return "unknown";
    }
}
