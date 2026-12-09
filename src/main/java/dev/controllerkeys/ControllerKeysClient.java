package dev.controllerkeys;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public class ControllerKeysClient implements ClientModInitializer {
	public static final String MOD_ID = "controllerkeys";

	private static KeyBinding toggleKey;
	private static KeyBinding forceKey;
	private static final boolean[] toggleWasDown = new boolean[1];
	private static final boolean[] forceWasDown = new boolean[1];
	private static final long[] lastToggleMs = new long[1];
	private static final long[] lastForceMs = new long[1];

	private static KeyboardOverlay overlay;
	private static Screen forcedScreen;
	private static final Set<Screen> hooked = Collections.newSetFromMap(new WeakHashMap<>());

	@Override
	public void onInitializeClient() {
		ModConfig.load();

		// Both appear under Options > Controls > Controller Keyboard and can be rebound.
		toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.controllerkeys.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F8, "category.controllerkeys"));
		forceKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.controllerkeys.force", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F9, "category.controllerkeys"));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			// A (re)init wipes the screen's widgets, including our keys; they get re-added on the next tick.
			if (overlay != null && overlay.screen() == screen) {
				overlay = null;
			}
			if (hooked.add(screen)) {
				// Minecraft does not feed key presses to the keybind system while a screen is open,
				// so catch our two keys on the screen itself.
				ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, modifiers) -> {
					if (toggleKey.matchesKey(key, scancode)) {
						toggleEnabled(client);
						return false;
					}
					if (forceKey.matchesKey(key, scancode)) {
						toggleForce(s);
						return false;
					}
					return true;
				});

				// Draw the keyboard last so item icons / slots never poke through it.
				ScreenEvents.afterRender(screen).register((s, drawContext, mouseX, mouseY, tickDelta) -> {
					if (overlay != null && overlay.screen() == s) {
						overlay.renderOverlay(drawContext, mouseX, mouseY, tickDelta);
					}
				});
				ScreenEvents.remove(screen).register(s -> {
					if (overlay != null && overlay.screen() == s) {
						overlay = null;
					}
					if (forcedScreen == s) {
						forcedScreen = null;
					}
				});
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(ControllerKeysClient::tick);
	}

	private static void tick(MinecraftClient client) {
		// Polling covers presses that arrive as a held-state change (e.g. from a controller mod).
		// toggleEnabled / toggleForce are debounced, so this can't double-fire with the screen key hook.
		boolean toggleFired = pressedEdge(toggleKey, toggleWasDown);
		boolean forceFired = pressedEdge(forceKey, forceWasDown);

		if (toggleFired) {
			toggleEnabled(client);
		}

		Screen screen = client.currentScreen;
		if (forcedScreen != null && forcedScreen != screen) {
			forcedScreen = null;
		}
		if (screen == null) {
			overlay = null;
			return;
		}

		if (forceFired) {
			toggleForce(screen);
		}

		if (!ModConfig.enabled) {
			return;
		}

		if (overlay != null && overlay.screen() != screen) {
			overlay = null;
		}
		if (overlay == null && (forcedScreen == screen || KeyboardOverlay.isCandidate(screen))) {
			overlay = new KeyboardOverlay(client, screen);
		}
		if (overlay != null) {
			overlay.tick(forcedScreen == screen);
		}
	}

	/** True once per press, whether the press arrives as a key event or as a held-state change. */
	private static boolean pressedEdge(KeyBinding key, boolean[] wasDown) {
		boolean fired = false;
		while (key.wasPressed()) {
			fired = true;
		}
		boolean down = key.isPressed();
		if (!fired && down && !wasDown[0]) {
			fired = true;
		}
		wasDown[0] = down;
		return fired;
	}

	/** Ignores repeats (held keys, or the same press seen by two code paths) within 300 ms. */
	private static boolean debounced(long[] last) {
		long now = System.currentTimeMillis();
		if (now - last[0] < 300) {
			return true;
		}
		last[0] = now;
		return false;
	}

	private static void toggleEnabled(MinecraftClient client) {
		if (debounced(lastToggleMs)) {
			return;
		}
		ModConfig.enabled = !ModConfig.enabled;
		ModConfig.save();
		if (!ModConfig.enabled && overlay != null) {
			overlay.detach();
			overlay = null;
		}
		SystemToast.add(client.getToastManager(), SystemToast.Type.PERIODIC_NOTIFICATION,
				Text.translatable("controllerkeys.toast.title"),
				Text.translatable(ModConfig.enabled ? "controllerkeys.toast.on" : "controllerkeys.toast.off"));
	}

	/** Show the keyboard on this screen even if no text box was detected, or hide it again. */
	private static void toggleForce(Screen screen) {
		if (!ModConfig.enabled || debounced(lastForceMs)) {
			return;
		}
		boolean mine = overlay != null && overlay.screen() == screen;
		if (mine && overlay.isShown()) {
			overlay.setUserHidden(true);
			if (forcedScreen == screen) {
				forcedScreen = null;
			}
		} else {
			forcedScreen = screen;
			if (mine) {
				overlay.setUserHidden(false);
			}
		}
	}
}
