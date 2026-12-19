package io.github.thebusybiscuit.slimefun4.core.guide;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import javax.annotation.Nonnull;

/**
 * This enum holds the different designs a {@link SlimefunGuide} can have.
 * Each constant corresponds to a {@link SlimefunGuideImplementation}.
 *
 * @author TheBusyBiscuit
 *
 * @see SlimefunGuide
 * @see SlimefunGuideImplementation
 *
 */
public enum SlimefunGuideMode {

    /**
     * This design is the standard layout used in survival mode.
     */
    SURVIVAL_MODE("Normal Mode"),

    /**
     * This is an admin-only design which creates a {@link SlimefunGuide} that allows
     * you to spawn in any {@link SlimefunItem}
     */
    CHEAT_MODE("Cheat Mode");

    private final String displayName;

    SlimefunGuideMode(@Nonnull String displayName) {
        this.displayName = displayName;
    }

    /**
     * Gets the display name of this guide layout.
     *
     * @return The display name of this guide layout.
     */
    public @Nonnull String getDisplayName() {
        return displayName;
    }
}
