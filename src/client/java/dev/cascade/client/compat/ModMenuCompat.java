package dev.cascade.client.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.cascade.client.gui.CascadeSettingsScreen;

/** Adds a settings button to Cascade's entry in Mod Menu (only loaded when Mod Menu is installed). */
public final class ModMenuCompat implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return CascadeSettingsScreen::new;
	}
}
