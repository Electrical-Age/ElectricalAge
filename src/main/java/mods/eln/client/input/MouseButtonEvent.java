package mods.eln.client.input;

/** 1.21.1 backport: 26.x's mouse button event, built from 1.21.1's (x, y, button) handler arguments. */
public record MouseButtonEvent(double x, double y, int button, int modifiers) {
    public MouseButtonEvent(double x, double y, int button) {
        this(x, y, button, 0);
    }

    public boolean hasShiftDown() {
        return net.minecraft.client.gui.screens.Screen.hasShiftDown();
    }

    public boolean hasControlDown() {
        return net.minecraft.client.gui.screens.Screen.hasControlDown();
    }

    public boolean hasAltDown() {
        return net.minecraft.client.gui.screens.Screen.hasAltDown();
    }
}
