package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.blocks.BlockPosition;
import io.github.thebusybiscuit.slimefun4.api.items.ItemSpawnReason;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.virtual.VirtualItemHandler.InventoryContext;
import io.github.thebusybiscuit.slimefun4.core.networks.NetworkManager;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.SlimefunItems;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The {@link CargoNetworkTask} is the actual {@link Runnable} responsible for moving {@link ItemStack ItemStacks}
 * around the {@link CargoNet}.
 *
 * Inbefore this was just a method in the {@link CargoNet} class.
 * However for aesthetic reasons but mainly to prevent the Cargo Task from showing up as
 * "lambda:xyz-123" in timing reports... this was moved.
 *
 * @see CargoNet
 * @see CargoUtils
 * @see AbstractItemNetwork
 *
 */
class CargoNetworkTask implements Runnable {

    private final NetworkManager manager;
    private final CargoNet network;
    private final Map<Location, Inventory> inventories = new HashMap<>();

    private final Map<Location, Integer> inputs;
    private final Map<Integer, List<Location>> outputs;

    @ParametersAreNonnullByDefault
    CargoNetworkTask(CargoNet network, Map<Location, Integer> inputs, Map<Integer, List<Location>> outputs) {
        this.network = network;
        this.manager = Slimefun.getNetworkManager();

        this.inputs = inputs;
        this.outputs = outputs;
    }

    @Override
    public void run() {
        long timestamp = System.nanoTime();

        try {
            /**
             * All operations happen here: Everything gets iterated from the Input Nodes.
             * (Apart from ChestTerminal Buses)
             */
            SlimefunItem inputNode = SlimefunItems.CARGO_INPUT_NODE.getItem();
            for (Map.Entry<Location, Integer> entry : inputs.entrySet()) {
                long nodeTimestamp = System.nanoTime();
                Location input = entry.getKey();
                Optional<Block> attachedBlock = network.getAttachedBlock(input);

                attachedBlock.ifPresent(block -> routeItems(input, block, entry.getValue(), outputs));

                // This will prevent this timings from showing up for the Cargo Manager
                timestamp += Slimefun.getProfiler().closeEntry(entry.getKey(), inputNode, nodeTimestamp);
            }
        } catch (Exception | LinkageError x) {
            Slimefun.logger()
                    .log(
                            Level.SEVERE,
                            x,
                            () -> "An Exception was caught while ticking a Cargo network @ "
                                    + new BlockPosition(network.getRegulator()));
        }

        // Submit a timings report
        Slimefun.getProfiler().closeEntry(network.getRegulator(), SlimefunItems.CARGO_MANAGER.getItem(), timestamp);
    }

    @ParametersAreNonnullByDefault
    private void routeItems(
            Location inputNode, Block inputTarget, int frequency, Map<Integer, List<Location>> outputNodes) {
        ItemStackAndInteger available = CargoUtils.peekWithdraw(network, inventories, inputNode.getBlock(), inputTarget);
        if (available == null) {
            return;
        }

        List<Location> destinations = outputNodes.get(frequency);
        if (destinations == null || destinations.isEmpty()) {
            return;
        }

        ItemStack template = available.getItem();
        var blockData = StorageCacheUtils.getBlock(inputNode);
        boolean roundRobin = Objects.equals(blockData.getData("round-robin"), "true");
        boolean smartFill = Objects.equals(blockData.getData("smart-fill"), "true");

        Map<Location, Integer> capacities = new HashMap<>();
        for (Location output : destinations) {
            Optional<Block> target = network.getAttachedBlock(output);
            if (target.isPresent()) {
                int capacity = CargoUtils.getInsertCapacity(
                        network, output.getBlock(), target.get(), template, smartFill);
                if (capacity > 0) {
                    capacities.put(output, capacity);
                }
            }
        }

        Map<Location, Integer> plan = createTransferPlan(destinations, capacities, template.getAmount(), roundRobin, inputNode);
        int plannedAmount = plan.values().stream().mapToInt(Integer::intValue).sum();
        if (plannedAmount <= 0) {
            return;
        }

        // Withdraw only the amount that the frozen destination plan can accommodate.
        ItemStackAndInteger withdrawn = CargoUtils.withdraw(
                network, inventories, inputNode.getBlock(), inputTarget, plannedAmount);
        if (withdrawn == null) {
            return;
        }

        ItemStack remaining = withdrawn.getItem();
        for (Map.Entry<Location, Integer> allocation : plan.entrySet()) {
            if (remaining == null || remaining.getAmount() <= 0) {
                break;
            }

            Optional<Block> target = network.getAttachedBlock(allocation.getKey());
            if (target.isEmpty()) {
                continue;
            }

            int requested = Math.min(allocation.getValue(), remaining.getAmount());
            int inserted = insertShare(
                    allocation.getKey().getBlock(), target.get(), remaining, requested, smartFill);
            if (inserted > 0) {
                remaining.setAmount(remaining.getAmount() - inserted);
                if (remaining.getAmount() <= 0) {
                    remaining = null;
                }
            }
        }

        if (remaining != null && remaining.getAmount() > 0) {
            insertItem(inputNode, inputTarget, withdrawn.getInt(), remaining);
        }

        if (roundRobin && !plan.isEmpty()) {
            Location last = null;
            for (Location output : plan.keySet()) {
                last = output;
            }
            if (last != null) {
                network.roundRobin.put(inputNode, last);
            }
        }
    }

    /**
     * Builds a capacity-first transfer plan. The returned allocations are fixed before
     * withdrawal begins; execution never recalculates or redistributes them.
     */
    private Map<Location, Integer> createTransferPlan(
            List<Location> destinations,
            Map<Location, Integer> capacities,
            int available,
            boolean roundRobin,
            Location inputNode) {
        Map<Location, Integer> plan = new java.util.LinkedHashMap<>();
        if (!roundRobin) {
            int remaining = available;
            for (Location output : destinations) {
                int capacity = capacities.getOrDefault(output, 0);
                int amount = Math.min(remaining, capacity);
                if (amount > 0) {
                    plan.put(output, amount);
                    remaining -= amount;
                }
                if (remaining <= 0) {
                    break;
                }
            }
            return plan;
        }

        Location previouslyServed = network.roundRobin.get(inputNode);
        int previousIndex = previouslyServed == null ? -1 : destinations.indexOf(previouslyServed);
        int startIndex = previousIndex < 0 ? 0 : (previousIndex + 1) % destinations.size();
        List<Location> active = new ArrayList<>();
        for (int i = 0; i < destinations.size(); i++) {
            Location output = destinations.get((startIndex + i) % destinations.size());
            if (capacities.getOrDefault(output, 0) > 0) {
                active.add(output);
            }
        }

        int remaining = available;
        while (remaining > 0 && !active.isEmpty()) {
            int share = calculateShare(remaining, active.size());
            List<Location> next = new ArrayList<>();
            for (Location output : active) {
                int alreadyPlanned = plan.getOrDefault(output, 0);
                int room = capacities.get(output) - alreadyPlanned;
                int amount = Math.min(share, room);
                if (amount > 0) {
                    plan.put(output, alreadyPlanned + amount);
                    remaining -= amount;
                }
                if (room >= share && remaining > 0) {
                    next.add(output);
                }
            }
            if (next.size() == active.size() && remaining > 0) {
                // Every active node had enough capacity for its share; continue to use
                // the same rotating order for the remaining supply.
                active = next;
            } else {
                active = next;
            }
        }
        return plan;
    }

    /**
     * Calculates an even share of the remaining supply for the remaining output nodes.
     *
     * @param remainingItems the number of items still available
     * @param remainingNodes the number of output nodes still to visit
     * @return the share assigned to the next output node
     */
    static int calculateShare(int remainingItems, int remainingNodes) {
        if (remainingItems <= 0 || remainingNodes <= 0) {
            return 0;
        }

        return 1 + (remainingItems - 1) / remainingNodes;
    }

    /**
     * Repeatedly returns leftover items to the input inventory until all items are inserted
     * or CargoUtils cannot make further progress in any eligible slot.
     */
    @Nullable @ParametersAreNonnullByDefault
    private ItemStack insertRemainder(Location inputNode, Block inputTarget, ItemStack item) {
        ItemStack remainder = item;

        while (remainder != null && remainder.getAmount() > 0) {
            int amountBefore = remainder.getAmount();
            ItemStackWrapper wrapper = ItemStackWrapper.wrap(remainder);
            remainder = CargoUtils.insert(
                    network, inventories, inputNode.getBlock(), inputTarget, false, remainder, wrapper);

            if (remainder != null && remainder.getAmount() >= amountBefore) {
                break;
            }
        }

        return remainder;
    }

    /**
     * Attempts to insert at most the requested share into one output node.
     *
     * CargoUtils.insert currently processes one eligible inventory slot per call, so repeat
     * while the node continues accepting items. Stop immediately when an attempt makes no progress.
     */
    @ParametersAreNonnullByDefault
    private int insertShare(Block node, Block target, ItemStack available, int requested, boolean smartFill) {
        int amountToInsert = Math.min(available.getAmount(), requested);
        ItemStack portion = available.clone();
        portion.setAmount(amountToInsert);
        int inserted = 0;

        while (portion != null && portion.getAmount() > 0) {
            int amountBefore = portion.getAmount();
            ItemStackWrapper wrapper = ItemStackWrapper.wrap(portion);
            portion = CargoUtils.insert(network, inventories, node, target, smartFill, portion, wrapper);

            if (portion == null) {
                inserted += amountBefore;
                break;
            }

            int amountAfter = portion.getAmount();
            inserted += amountBefore - amountAfter;

            if (amountAfter >= amountBefore) {
                break;
            }
        }

        return inserted;
    }

    /**
     * Rotates the destination deque so the node at the given index is considered first.
     *
     * @param index
     *            The index of the destination that should be considered first
     * @param outputNodes
     *            The destination node locations to rotate
     */
    private void roundRobinSort(int index, Deque<Location> outputNodes) {
        for (int i = 0; i < index; i++) {
            Location temp = outputNodes.removeFirst();
            outputNodes.addLast(temp);
        }
    }
}
