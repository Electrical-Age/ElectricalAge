package mods.eln.client.input;

import org.lwjgl.glfw.GLFW;

/** 1.21.1 backport: 26.x's key event, built from 1.21.1's (keyCode, scanCode, modifiers) handler arguments. */
public record KeyEvent(int key, int scancode, int modifiers) {
    public boolean hasShiftDown() {
        return (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
    }

    public boolean hasControlDown() {
        return (modifiers & (net.minecraft.client.Minecraft.ON_OSX ? GLFW.GLFW_MOD_SUPER : GLFW.GLFW_MOD_CONTROL)) != 0;
    }

    /** Control, or Command on macOS (as 26.x's hasControlDownWithQuirk). */
    public boolean hasControlDownWithQuirk() {
        return hasControlDown();
    }

    public boolean hasAltDown() {
        return (modifiers & GLFW.GLFW_MOD_ALT) != 0;
    }

    public boolean isEscape() {
        return key == GLFW.GLFW_KEY_ESCAPE;
    }

    public boolean isConfirmation() {
        return key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
    }

    public boolean isSelectAll() {
        return net.minecraft.client.gui.screens.Screen.isSelectAll(key);
    }

    public boolean isCopy() {
        return net.minecraft.client.gui.screens.Screen.isCopy(key);
    }

    public boolean isPaste() {
        return net.minecraft.client.gui.screens.Screen.isPaste(key);
    }

    public boolean isCut() {
        return net.minecraft.client.gui.screens.Screen.isCut(key);
    }
}
