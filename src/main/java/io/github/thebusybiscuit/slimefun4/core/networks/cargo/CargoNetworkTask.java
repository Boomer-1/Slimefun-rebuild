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
        ItemStackAndInteger slot = CargoUtils.withdraw(network, inventories, inputNode.getBlock(), inputTarget);

        if (slot == null) {
            return;
        }

        ItemStack stack = slot.getItem();
        int previousSlot = slot.getInt();
        List<Location> destinations = outputNodes.get(frequency);

        if (destinations != null) {
            stack = distributeItem(stack, inputNode, destinations);
        }

        if (stack != null) {
            insertItem(inputNode, inputTarget, previousSlot, stack);
        }
    }

    @ParametersAreNonnullByDefault
    private void insertItem(Location inputNode, Block inputTarget, int previousSlot, ItemStack item) {
        Inventory inv = inventories.get(inputTarget.getLocation());

        if (inv != null) {
            ItemStack rest = item;

            // Prefer restoring the item to the slot it was withdrawn from.
            if (inv.getItem(previousSlot) == null) {
                rest = Slimefun.getItemStackService().addItem(inv, rest, InventoryContext.CARGO_INSERT, previousSlot);
            }

            // If that slot is no longer available, use the target's normal Cargo insertion slots.
            if (rest != null) {
                rest = insertRemainder(inputNode, inputTarget, rest);
            }

            if (rest != null && !manager.isItemDeletionEnabled()) {
                // If the item still couldn't be inserted, simply drop it on the ground.
                SlimefunUtils.spawnItem(inputTarget.getLocation().add(0, 1, 0), rest, ItemSpawnReason.CARGO_OVERFLOW);
            }
        } else {
            DirtyChestMenu menu = CargoUtils.getChestMenu(inputTarget);

            if (menu != null) {
                if (menu.getItemInSlot(previousSlot) == null) {
                    menu.replaceExistingItem(previousSlot, item);
                } else {
                    ItemStack rest = insertRemainder(inputNode, inputTarget, item);

                    if (rest != null && !manager.isItemDeletionEnabled()) {
                        SlimefunUtils.spawnItem(
                                inputTarget.getLocation().add(0, 1, 0), rest, ItemSpawnReason.CARGO_OVERFLOW);
                    }
                }
            }
        }
    }

    @Nullable @ParametersAreNonnullByDefault
    private ItemStack distributeItem(ItemStack stack, Location inputNode, List<Location> outputNodes) {
        if (outputNodes.isEmpty()) {
            return stack;
        }

        var blockData = StorageCacheUtils.getBlock(inputNode);
        boolean roundrobin = Objects.equals(blockData.getData("round-robin"), "true");
        boolean smartFill = Objects.equals(blockData.getData("smart-fill"), "true");

        if (!roundrobin) {
            // With round-robin disabled, preserve the existing destination order and fill each node in turn.
            ItemStack item = stack;
            for (Location output : outputNodes) {
                if (item == null) {
                    break;
                }

                Optional<Block> target = network.getAttachedBlock(output);

                if (target.isPresent()) {
                    int inserted = insertShare(output.getBlock(), target.get(), item, item.getAmount(), smartFill);
                    if (inserted > 0) {
                        item.setAmount(item.getAmount() - inserted);
                        if (item.getAmount() <= 0) {
                            item = null;
                        }
                    }
                }
            }

            return item;
        }

        Location previouslyServed = network.roundRobin.get(inputNode);
        int previousIndex = previouslyServed == null ? -1 : outputNodes.indexOf(previouslyServed);
        int startIndex = previousIndex < 0 ? 0 : (previousIndex + 1) % outputNodes.size();

        Deque<Location> destinations = new ArrayDeque<>(outputNodes);
        roundRobinSort(startIndex, destinations);

        ItemStack item = stack;
        List<Location> candidates = new ArrayList<>(destinations);
        Location lastServed = null;

        // Repeat with nodes that accepted their full share. This lets earlier nodes take
        // any remaining supply when a later node is unavailable or has limited capacity.
        while (item != null && item.getAmount() > 0 && !candidates.isEmpty()) {
            int remainingNodes = candidates.size();
            List<Location> nextCandidates = new ArrayList<>();
            Location lastFullyServed = null;

            for (Location output : candidates) {
                if (item == null || item.getAmount() <= 0) {
                    break;
                }

                // Give each remaining node an equal share of the supply still available.
                int share = calculateShare(item.getAmount(), remainingNodes);
                int inserted = 0;
                Optional<Block> target = network.getAttachedBlock(output);

                if (target.isPresent()) {
                    inserted = insertShare(output.getBlock(), target.get(), item, share, smartFill);
                }

                if (inserted > 0) {
                    item.setAmount(item.getAmount() - inserted);
                    lastServed = output;
                    if (item.getAmount() <= 0) {
                        item = null;
                        break;
                    }
                }

                // A node that accepted less than its share could not accept more this pass.
                // Only nodes that accepted the full share need another opportunity.
                if (inserted == share && inserted > 0) {
                    nextCandidates.add(output);
                    lastFullyServed = output;
                }

                remainingNodes--;
            }

            if (nextCandidates.isEmpty()) {
                break;
            }

            // Rotate the next pass so the node after the last fully served node goes first.
            if (lastFullyServed != null) {
                int nextStart = (nextCandidates.indexOf(lastFullyServed) + 1) % nextCandidates.size();
                Deque<Location> nextDestinations = new ArrayDeque<>(nextCandidates);
                roundRobinSort(nextStart, nextDestinations);
                candidates = new ArrayList<>(nextDestinations);
            } else {
                candidates = nextCandidates;
            }
        }

        if (lastServed != null) {
            // Store the actual node, not a list index, so network changes cannot corrupt the rotation.
            network.roundRobin.put(inputNode, lastServed);
        }

        return item != null && item.getAmount() > 0 ? item : null;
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
