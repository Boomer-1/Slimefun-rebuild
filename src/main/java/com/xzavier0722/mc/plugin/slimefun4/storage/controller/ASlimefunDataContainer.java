package com.xzavier0722.mc.plugin.slimefun4.storage.controller;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.Getter;

/**
 * Abstract class for Slimefun data containers.
 * <p>
 * This class stores Slimefun-specific data containers, including the Slimefun ID
 * and a flag indicating whether the container is pending removal.
 *
 * @author NoRainCity
 *
 * @see ADataController
 */
public abstract class ASlimefunDataContainer extends ADataContainer {
    @Getter
    private final String sfId;

    @Getter
    private volatile boolean pendingRemove = false;

    // Use a weak hash map to capture pending removal data. If the container is finally removed,
    // it will not cause a memory leak.
    private static final WeakHashMap<ASlimefunDataContainer, Map<String, String>> capturedPendingRemoveData =
            new WeakHashMap<>();

    protected void setWhilePendingRemove(String key, @Nullable String value) {
        if (pendingRemove) {
            Map<String, String> map;
            synchronized (capturedPendingRemoveData) {
                map = capturedPendingRemoveData.computeIfAbsent(this, (k) -> new ConcurrentHashMap<>());
            }
            if (value != null) {
                map.put(key, value);
            } else {
                map.remove(key);
            }
        }
    }

    public void setPendingRemove(boolean val) {
        if (val) {
            pendingRemove = true;
        } else {
            // Save keys during the pendingRemove period.
            // If the data is truly removed, it will be garbage-collected, and the captured data
            // will be automatically removed from the capture map.
            pendingRemove = false;
            Map<String, String> map;
            synchronized (capturedPendingRemoveData) {
                map = capturedPendingRemoveData.remove(this);
            }
            if (map != null) {
                for (var entry : map.entrySet()) {
                    setData(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    @ParametersAreNonnullByDefault
    public void setData(String key, String val) {
        checkData();
        setCacheInternal(key, val, true);
        if (isPendingRemove()) {
            // Someone is modifying removed block data or virtual block data. DO NOT SAVE.
            // Save the key-value pair for later use.
            setWhilePendingRemove(key, val);
            return;
        } else {
            scheduleUpdateData(key);
        }
    }

    @ParametersAreNonnullByDefault
    public void removeData(String key) {
        if (removeCacheInternal(key) != null || !isDataLoaded()) {
            if (isPendingRemove()) {
                setWhilePendingRemove(key, null);
            } else {
                scheduleUpdateData(key);
            }
        }
    }

    @ParametersAreNonnullByDefault
    public abstract void scheduleUpdateData(String key);

    public ASlimefunDataContainer(String key, String sfId) {
        super(key);
        this.sfId = sfId;
    }

    public ASlimefunDataContainer(String key, ADataContainer other, String sfId) {
        super(key, other);
        this.sfId = sfId;
    }
}
