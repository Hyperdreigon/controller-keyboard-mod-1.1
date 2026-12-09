package dev.controllerkeys;

import dev.controllerkeys.mixin.ScreenAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.ParentElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
import net.minecraft.client.gui.screen.ingame.BookEditScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * An on-screen keyboard attached to one screen instance.
 *
 * The keys are ordinary ButtonWidgets added to the screen, so mouse, virtual cursor and
 * controller focus navigation all work on them. Presses are forwarded to the screen's text
 * input (the last focused text box, or the first visible one), by temporarily moving focus
 * there, so the screen handles them exactly like physical key presses.
 *
 * The panel has a drag bar (move), a "+" grip in the bottom-right corner (resize) and a Reset
 * button. Position and size are remembered per screen class. When the keyboard is hidden, a small
 * "Keys" button shows where it was so it can be brought back without any keybind.
 */
final class KeyboardOverlay {

	private enum Kind { CHAR, BACKSPACE, ENTER, SHIFT, SYMBOLS, LEFT, SPACE, RIGHT, TAB, HIDE }

	private record Spec(Kind kind, int col, float units) {
	}

	private static final class Key {
		final Spec spec;
		final int row;
		int relX;
		int relY;
		ButtonWidget widget;

		Key(Spec spec, int row) {
			this.spec = spec;
			this.row = row;
		}
	}

	private interface DragAction {
		void start(double mouseX, double mouseY);

		void drag(double mouseX, double mouseY);
	}

	/** A button that reports mouse drags instead of being pressed. */
	private static final class DragHandle extends ButtonWidget {
		private final DragAction action;
		private boolean grabbed;

		DragHandle(int width, int height, String label, DragAction action) {
			super(0, 0, width, height, Text.literal(label), button -> { }, DEFAULT_NARRATION_SUPPLIER);
			this.action = action;
		}

		@Override
		public boolean mouseClicked(double mouseX, double mouseY, int button) {
			if (!this.active || !this.visible || button != 0 || !this.isMouseOver(mouseX, mouseY)) {
				return false;
			}
			grabbed = true;
			action.start(mouseX, mouseY);
			return true;
		}

		@Override
		public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
			if (!grabbed) {
				return false;
			}
			action.drag(mouseX, mouseY);
			return true;
		}

		@Override
		public boolean mouseReleased(double mouseX, double mouseY, int button) {
			if (!grabbed) {
				return false;
			}
			grabbed = false;
			return true;
		}

		void release() {
			grabbed = false;
		}
	}

	// Character layers. Row lengths: 10, 10, 9, 10 in every layer.
	private static final String[] LOWER = {"1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm,./"};
	private static final String[] UPPER = {"1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM,./"};
	private static final String[] SYMBOLS = {"!@#$%^&*()", "~`-_=+[]{}", "\\|:;\"'<>?", ",./?!-_@#&"};

	private static final List<List<Spec>> ROWS = buildRows();
	private static final int GAP = 2;
	private static final int HEADER_H = 12;
	private static final int RESET_W = 38;
	private static final int GRIP = 9;
	private static final int RESTORE_W = 30;
	private static final int RESTORE_H = 14;
	private static final float ROW_UNITS = 11.5f; // width of the widest row, in key units
	private static final int MIN_UNIT = 12;
	private static final int MAX_UNIT = 48;

	private final MinecraftClient client;
	private final Screen screen;
	private final String layoutKey;
	private final List<Key> keys = new ArrayList<>();

	private DragHandle header;
	private ButtonWidget reset;
	private DragHandle grip;
	private final ButtonWidget restore;

	// geometry (pixels in scaled GUI coordinates)
	private int unit;
	private int keyH;
	private int panelW;
	private int panelH;
	private int left;
	private int top;
	private boolean custom;       // true once the player has moved/resized it (or a saved layout exists)
	private boolean dirty;        // layout changed, save when the mouse button is released
	private boolean pendingReset;

	// drag bookkeeping
	private double grabX;
	private double grabY;
	private double resizeStartX;
	private int resizeStartW;

	private boolean shown;
	private boolean userHidden;
	private boolean busy;
	private int shift; // 0 = off, 1 = next letter only, 2 = caps lock
	private boolean symbols;

	private Element lastText;      // last focused text input
	private Element lastExternal;  // last focused element that is not one of our widgets
	private TextFieldWidget firstVisibleField;

	private final DragAction moveAction = new DragAction() {
		@Override
		public void start(double mouseX, double mouseY) {
			grabX = mouseX - left;
			grabY = mouseY - top;
		}

		@Override
		public void drag(double mouseX, double mouseY) {
			custom = true;
			left = (int) Math.round(mouseX - grabX);
			top = (int) Math.round(mouseY - grabY);
			positionWidgets();
			dirty = true;
		}
	};

	private final DragAction resizeAction = new DragAction() {
		@Override
		public void start(double mouseX, double mouseY) {
			resizeStartX = mouseX;
			resizeStartW = panelW;
		}

		@Override
		public void drag(double mouseX, double mouseY) {
			custom = true;
			double wanted = resizeStartW + (mouseX - resizeStartX);
			int newUnit = clampUnit(Math.round((float) wanted / ROW_UNITS));
			if (newUnit != unit) {
				unit = newUnit;
				buildWidgets(grip); // keep the grip we are dragging, rebuild everything else
			}
			dirty = true;
		}
	};

	KeyboardOverlay(MinecraftClient client, Screen screen) {
		this.client = client;
		this.screen = screen;
		this.layoutKey = screen.getClass().getName();

		ModConfig.Layout saved = ModConfig.getLayout(layoutKey);
		if (saved != null) {
			custom = true;
			unit = clampUnit(Math.round(saved.w() * screen.width / ROW_UNITS));
			left = Math.round(saved.x() * screen.width);
			top = Math.round(saved.y() * screen.height);
		} else {
			unit = defaultUnit();
		}

		restore = ButtonWidget.builder(Text.literal("Keys"), button -> userHidden = false)
				.dimensions(0, 0, RESTORE_W, RESTORE_H)
				.build();
		((ScreenAccessor) screen).controllerkeys$addDrawableChild(restore);

		buildWidgets(null);
	}

	// ---------------------------------------------------------------- layout

	private static List<List<Spec>> buildRows() {
		List<List<Spec>> rows = new ArrayList<>();

		List<Spec> r0 = new ArrayList<>();
		for (int i = 0; i < 10; i++) r0.add(new Spec(Kind.CHAR, i, 1f));
		r0.add(new Spec(Kind.BACKSPACE, 0, 1.5f));
		rows.add(r0);

		List<Spec> r1 = new ArrayList<>();
		for (int i = 0; i < 10; i++) r1.add(new Spec(Kind.CHAR, i, 1f));
		rows.add(r1);

		List<Spec> r2 = new ArrayList<>();
		for (int i = 0; i < 9; i++) r2.add(new Spec(Kind.CHAR, i, 1f));
		r2.add(new Spec(Kind.ENTER, 0, 2f));
		rows.add(r2);

		List<Spec> r3 = new ArrayList<>();
		r3.add(new Spec(Kind.SHIFT, 0, 1.5f));
		for (int i = 0; i < 10; i++) r3.add(new Spec(Kind.CHAR, i, 1f));
		rows.add(r3);

		List<Spec> r4 = new ArrayList<>();
		r4.add(new Spec(Kind.SYMBOLS, 0, 1.5f));
		r4.add(new Spec(Kind.LEFT, 0, 1f));
		r4.add(new Spec(Kind.SPACE, 0, 4f));
		r4.add(new Spec(Kind.RIGHT, 0, 1f));
		r4.add(new Spec(Kind.TAB, 0, 1f));
		r4.add(new Spec(Kind.HIDE, 0, 1.5f));
		rows.add(r4);

		return rows;
	}

	private int maxUnitForScreen() {
		return Math.max(MIN_UNIT, Math.min(MAX_UNIT, (int) ((screen.width - 8) / ROW_UNITS)));
	}

	private int clampUnit(int value) {
		return Math.max(MIN_UNIT, Math.min(maxUnitForScreen(), value));
	}

	private int defaultUnit() {
		return clampUnit(Math.min(26, (screen.width - 24) / 12));
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/**
	 * (Re)creates the widgets for the current unit size. {@code preserved} is a handle that is
	 * being dragged right now and must stay the same object, otherwise the drag would be lost.
	 */
	private void buildWidgets(ButtonWidget preserved) {
		ScreenAccessor accessor = (ScreenAccessor) screen;

		for (Key key : keys) {
			accessor.controllerkeys$remove(key.widget);
		}
		keys.clear();
		if (header != null && header != preserved) {
			accessor.controllerkeys$remove(header);
			header = null;
		}
		if (reset != null && reset != preserved) {
			accessor.controllerkeys$remove(reset);
			reset = null;
		}
		if (grip != null && grip != preserved) {
			accessor.controllerkeys$remove(grip);
			grip = null;
		}

		panelW = Math.round(ROW_UNITS * unit);
		keyH = Math.max(12, Math.round(unit * 0.85f));
		panelH = HEADER_H + GAP + ROWS.size() * keyH + (ROWS.size() - 1) * GAP;

		if (header == null) {
			header = new DragHandle(panelW - RESET_W - GAP, HEADER_H, ":: drag to move ::", moveAction);
			accessor.controllerkeys$addDrawableChild(header);
		}
		if (reset == null) {
			reset = ButtonWidget.builder(Text.literal("Reset"), button -> pendingReset = true)
					.dimensions(0, 0, RESET_W, HEADER_H)
					.build();
			accessor.controllerkeys$addDrawableChild(reset);
		}
		if (grip == null) {
			grip = new DragHandle(GRIP, GRIP, "+", resizeAction);
			accessor.controllerkeys$addDrawableChild(grip);
		}

		for (int r = 0; r < ROWS.size(); r++) {
			List<Spec> row = ROWS.get(r);
			float total = 0;
			for (Spec s : row) {
				total += s.units();
			}
			float cursor = (panelW - total * unit) / 2f;
			int keyY = HEADER_H + GAP + r * (keyH + GAP);
			for (Spec spec : row) {
				int x0 = Math.round(cursor);
				int x1 = Math.round(cursor + spec.units() * unit);
				cursor += spec.units() * unit;

				Key key = new Key(spec, r);
				key.relX = x0;
				key.relY = keyY;
				key.widget = ButtonWidget.builder(Text.empty(), button -> onKey(key))
						.dimensions(0, 0, Math.max(8, x1 - x0 - GAP), keyH)
						.build();
				accessor.controllerkeys$addDrawableChild(key.widget);
				keys.add(key);
			}
		}

		refreshLabels();
		applyState();
		positionWidgets();
	}

	private String[] layer() {
		return symbols ? SYMBOLS : (shift != 0 ? UPPER : LOWER);
	}

	private void refreshLabels() {
		String[] layer = layer();
		for (Key key : keys) {
			String label = switch (key.spec.kind()) {
				case CHAR -> String.valueOf(layer[key.row].charAt(key.spec.col()));
				case BACKSPACE -> "Bksp";
				case ENTER -> "Enter";
				case SHIFT -> shift == 2 ? "CAPS" : (shift == 1 ? "SHIFT" : "Shift");
				case SYMBOLS -> symbols ? "ABC" : "?123";
				case LEFT -> "<";
				case SPACE -> "Space";
				case RIGHT -> ">";
				case TAB -> "Tab";
				case HIDE -> "Hide";
			};
			key.widget.setMessage(Text.literal(label));
		}
	}

	private boolean restoreVisible() {
		return !shown && userHidden;
	}

	private void applyState() {
		for (Key key : keys) {
			key.widget.visible = shown;
			key.widget.active = shown && !(key.spec.kind() == Kind.SHIFT && symbols);
		}
		for (ClickableWidget handle : new ClickableWidget[]{header, reset, grip}) {
			if (handle != null) {
				handle.visible = shown;
				handle.active = shown;
			}
		}
		restore.visible = restoreVisible();
		restore.active = restoreVisible();
	}

	private void positionWidgets() {
		left = clamp(left, 0, Math.max(0, screen.width - panelW));
		top = clamp(top, 0, Math.max(0, screen.height - panelH));

		for (Key key : keys) {
			key.widget.setX(left + key.relX);
			key.widget.setY(top + key.relY);
		}
		header.setX(left);
		header.setY(top);
		reset.setX(left + panelW - RESET_W);
		reset.setY(top);
		grip.setX(left + panelW - GRIP);
		grip.setY(top + panelH - GRIP);
		restore.setX(left);
		restore.setY(top);
	}

	/** Automatic placement until the player moves it: centered, top or bottom depending on the text box. */
	private void place() {
		if (!custom) {
			left = (screen.width - panelW) / 2;
			Element ref = lastText != null ? lastText : firstVisibleField;
			// Chat's text box sits at the bottom of the screen, so the keyboard goes to the top there.
			boolean topSide = ref instanceof ClickableWidget w && w.getY() > screen.height / 2;
			top = topSide ? 6 : screen.height - panelH - 6;
		}
		positionWidgets();
	}

	private void saveLayout() {
		if (!custom) {
			return;
		}
		ModConfig.setLayout(layoutKey, new ModConfig.Layout(
				left / (float) screen.width, top / (float) screen.height, panelW / (float) screen.width));
		ModConfig.save();
	}

	// ---------------------------------------------------------------- state

	Screen screen() {
		return screen;
	}

	boolean isShown() {
		return shown;
	}

	void setUserHidden(boolean hidden) {
		this.userHidden = hidden;
	}

	static boolean isSpecial(Screen screen) {
		return screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen;
	}

	/** Should we attach a keyboard to this screen at all? (it only shows while a text box is visible) */
	static boolean isCandidate(Screen screen) {
		if (isSpecial(screen)) {
			return true;
		}
		List<TextFieldWidget> fields = new ArrayList<>();
		for (Element e : screen.children()) {
			collect(e, fields);
		}
		return !fields.isEmpty();
	}

	private static void collect(Element element, List<TextFieldWidget> out) {
		if (element instanceof TextFieldWidget field) {
			out.add(field);
		}
		if (element instanceof ParentElement parent) {
			for (Element child : parent.children()) {
				collect(child, out);
			}
		}
	}

	private static boolean isTextInput(Element element) {
		if (element instanceof TextFieldWidget) {
			return true;
		}
		return element instanceof ParentElement parent
				&& parent.getFocused() != null
				&& isTextInput(parent.getFocused());
	}

	private boolean isOurs(Element element) {
		if (element == null) {
			return false;
		}
		if (element == header || element == reset || element == grip || element == restore) {
			return true;
		}
		for (Key key : keys) {
			if (key.widget == element) {
				return true;
			}
		}
		return false;
	}

	void tick(boolean forced) {
		if (pendingReset) {
			pendingReset = false;
			ModConfig.clearLayout(layoutKey);
			custom = false;
			dirty = false;
			if (isOurs(screen.getFocused())) {
				screen.setFocused(lastExternal);
			}
			unit = defaultUnit();
			buildWidgets(null);
		}

		boolean leftDown = GLFW.glfwGetMouseButton(client.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
		if (!leftDown) {
			header.release();
			grip.release();
			if (dirty) {
				saveLayout();
				dirty = false;
			}
		}

		List<TextFieldWidget> fields = new ArrayList<>();
		for (Element e : screen.children()) {
			collect(e, fields);
		}
		firstVisibleField = null;
		for (TextFieldWidget field : fields) {
			if (field.visible && field.active) {
				firstVisibleField = field;
				break;
			}
		}

		if (screen.getFocused() == restore && !restore.visible) {
			screen.setFocused(lastExternal); // the "Keys" button vanished after being clicked
		}

		Element focused = screen.getFocused();
		if (focused != null && !isOurs(focused)) {
			if (focused != lastExternal && isTextInput(focused)) {
				userHidden = false; // player moved onto a text box again
			}
			lastExternal = focused;
			if (isTextInput(focused)) {
				lastText = focused;
			}
		}
		if (lastText instanceof ClickableWidget w && !w.visible) {
			lastText = null; // e.g. creative search box after switching tabs
		}

		boolean want = !userHidden && (forced || isSpecial(screen) || firstVisibleField != null);
		setShown(want);
		place();
		if (shown && lastText != null) {
			// keep the text cursor visible even though one of our buttons owns screen focus
			lastText.setFocused(true);
		}
	}

	private void setShown(boolean want) {
		if (!want && shown) {
			Element focused = screen.getFocused();
			if (isOurs(focused)) {
				screen.setFocused(lastExternal);
			}
		}
		shown = want;
		applyState();
	}

	void detach() {
		Element focused = screen.getFocused();
		if (isOurs(focused)) {
			screen.setFocused(lastExternal);
		}
		ScreenAccessor accessor = (ScreenAccessor) screen;
		for (Key key : keys) {
			accessor.controllerkeys$remove(key.widget);
		}
		keys.clear();
		accessor.controllerkeys$remove(header);
		accessor.controllerkeys$remove(reset);
		accessor.controllerkeys$remove(grip);
		accessor.controllerkeys$remove(restore);
		shown = false;
	}

	void renderOverlay(DrawContext context, int mouseX, int mouseY, float delta) {
		if (!shown && !restoreVisible()) {
			return;
		}
		context.getMatrices().push();
		// above item icons and the carried stack, below tooltips
		context.getMatrices().translate(0, 0, 300);
		if (shown) {
			context.fill(left - 4, top - 4, left + panelW + 4, top + panelH + 4, 0xE0101010);
			header.render(context, mouseX, mouseY, delta);
			reset.render(context, mouseX, mouseY, delta);
			for (Key key : keys) {
				key.widget.render(context, mouseX, mouseY, delta);
			}
			grip.render(context, mouseX, mouseY, delta);
		} else {
			restore.render(context, mouseX, mouseY, delta);
		}
		context.getMatrices().pop();
	}

	// ---------------------------------------------------------------- input

	private void onKey(Key key) {
		switch (key.spec.kind()) {
			case CHAR -> {
				dispatchChar(layer()[key.row].charAt(key.spec.col()));
				if (shift == 1) {
					shift = 0;
					refreshLabels();
				}
			}
			case SPACE -> dispatchChar(' ');
			case BACKSPACE -> dispatchKey(GLFW.GLFW_KEY_BACKSPACE);
			case ENTER -> dispatchKey(GLFW.GLFW_KEY_ENTER);
			case LEFT -> dispatchKey(GLFW.GLFW_KEY_LEFT);
			case RIGHT -> dispatchKey(GLFW.GLFW_KEY_RIGHT);
			case TAB -> dispatchKey(GLFW.GLFW_KEY_TAB);
			case SHIFT -> {
				shift = (shift + 1) % 3;
				refreshLabels();
			}
			case SYMBOLS -> {
				symbols = !symbols;
				refreshLabels();
				applyState();
			}
			case HIDE -> userHidden = true; // next tick hides it, shows the "Keys" button and hands focus back
		}
	}

	private Element resolveTarget() {
		if (isSpecial(screen)) {
			return null; // sign/book screens take typed characters directly
		}
		if (lastText != null) {
			return lastText;
		}
		if (firstVisibleField != null) {
			return firstVisibleField;
		}
		return lastExternal;
	}

	/** Runs an input action with focus temporarily on the real text input, then puts focus back. */
	private void run(Runnable action) {
		if (busy) {
			return;
		}
		busy = true;
		try {
			Element previous = screen.getFocused();
			Element target = resolveTarget();
			screen.setFocused(target);
			if (target != null) {
				target.setFocused(true);
			}
			action.run();
			if (client.currentScreen == screen) { // Enter in chat closes the screen
				screen.setFocused(previous);
				if (target != null) {
					target.setFocused(true);
				}
			}
		} finally {
			busy = false;
		}
	}

	private void dispatchChar(char c) {
		run(() -> screen.charTyped(c, 0));
	}

	private void dispatchKey(int keyCode) {
		run(() -> {
			screen.keyPressed(keyCode, 0, 0);
			if (client.currentScreen == screen) {
				screen.keyReleased(keyCode, 0, 0);
			}
		});
	}
}
