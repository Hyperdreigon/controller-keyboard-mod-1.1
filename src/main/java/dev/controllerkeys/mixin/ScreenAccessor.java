package dev.controllerkeys.mixin;

import net.minecraft.client.gui.Drawable;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.Selectable;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Lets the mod add (and remove) real child widgets on any screen, so the keyboard keys
 * take part in mouse clicks, virtual-cursor clicks and controller focus navigation
 * exactly like normal buttons.
 */
@Mixin(Screen.class)
public interface ScreenAccessor {

	@Invoker("addDrawableChild")
	<T extends Element & Drawable & Selectable> T controllerkeys$addDrawableChild(T drawableElement);

	@Invoker("remove")
	void controllerkeys$remove(Element child);
}
