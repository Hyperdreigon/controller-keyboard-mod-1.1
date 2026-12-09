package dev.controllerkeys;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persisted settings (config/controllerkeys.json):
 *  - enabled: is the on-screen keyboard enabled at all?
 *  - layouts: where the keyboard sits per screen, stored as fractions of the screen size so it
 *             survives GUI scale / window size changes.
 */
public final class ModConfig {
	/** x / y = top-left corner as a fraction of screen width / height, w = panel width as a fraction of screen width. */
	public record Layout(float x, float y, float w) {
	}

	public static boolean enabled = true;

	private static final Map<String, Layout> LAYOUTS = new LinkedHashMap<>();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private ModConfig() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("controllerkeys.json");
	}

	public static Layout getLayout(String screenKey) {
		return LAYOUTS.get(screenKey);
	}

	public static void setLayout(String screenKey, Layout layout) {
		LAYOUTS.put(screenKey, layout);
	}

	public static void clearLayout(String screenKey) {
		if (LAYOUTS.remove(screenKey) != null) {
			save();
		}
	}

	public static void load() {
		Path file = file();
		if (!Files.exists(file)) {
			return;
		}
		try {
			JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
			if (json.has("enabled")) {
				enabled = json.get("enabled").getAsBoolean();
			}
			if (json.has("layouts") && json.get("layouts").isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("layouts").entrySet()) {
					try {
						JsonObject o = entry.getValue().getAsJsonObject();
						LAYOUTS.put(entry.getKey(), new Layout(
								o.get("x").getAsFloat(), o.get("y").getAsFloat(), o.get("w").getAsFloat()));
					} catch (Exception ignored) {
						// skip a malformed entry, keep the rest
					}
				}
			}
		} catch (Exception e) {
			System.err.println("[controllerkeys] Could not read config, using defaults: " + e);
		}
	}

	public static void save() {
		JsonObject json = new JsonObject();
		json.addProperty("enabled", enabled);
		JsonObject layouts = new JsonObject();
		for (Map.Entry<String, Layout> entry : LAYOUTS.entrySet()) {
			JsonObject o = new JsonObject();
			o.addProperty("x", entry.getValue().x());
			o.addProperty("y", entry.getValue().y());
			o.addProperty("w", entry.getValue().w());
			layouts.add(entry.getKey(), o);
		}
		json.add("layouts", layouts);
		try {
			Files.writeString(file(), GSON.toJson(json) + System.lineSeparator());
		} catch (IOException e) {
			System.err.println("[controllerkeys] Could not save config: " + e);
		}
	}
}
