package com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes;

import city.norain.slimefun4.api.menu.UniversalMenu;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalData;
import lombok.Getter;

/**
 * This enum is used to declare the characteristics of {@link SlimefunUniversalData}.
 * Universal data can have one or multiple characteristics.
 * <p>
 * By default, universal data has the characteristic of being a key-value container.
 *
 * @see SlimefunUniversalData
 * @see SlimefunUniversalBlockData
 */
@Getter
public enum UniversalDataTrait {
    /**
     * The BLOCK trait indicates that this universal data belongs to {@link SlimefunUniversalBlockData}.
     */
    BLOCK("location"),

    /**
     * The INVENTORY trait indicates that this universal data has a {@link UniversalMenu}.
     */
    INVENTORY("");

    private final String reservedKey;

    UniversalDataTrait(String reservedKey) {
        this.reservedKey = reservedKey;
    }

    public static boolean isReservedKey(String key) {
        for (UniversalDataTrait trait : UniversalDataTrait.values()) {
            if (trait.getReservedKey().equals(key)) {
                return true;
            }
        }

        return false;
    }
}
