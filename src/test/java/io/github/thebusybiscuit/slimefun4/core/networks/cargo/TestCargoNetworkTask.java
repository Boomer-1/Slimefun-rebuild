package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TestCargoNetworkTask {

    @Test
    @DisplayName("Round-robin divides supply evenly across destinations")
    void testEvenDistribution() {
        Map<String, Integer> capacities = Map.of("A", 64, "B", 64, "C", 64);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 10, true, 0);

        Assertions.assertEquals(Map.of("A", 4, "B", 3, "C", 3), plan);
    }

    @Test
    @DisplayName("Capacity limits are applied before supply is withdrawn")
    void testCapacityLimits() {
        Map<String, Integer> capacities = Map.of("A", 3, "B", 10, "C", 10);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 20, true, 0);

        Assertions.assertEquals(20, plan.values().stream().mapToInt(Integer::intValue).sum());
        Assertions.assertEquals(3, plan.get("A"));
        Assertions.assertEquals(9, plan.get("B"));
        Assertions.assertEquals(8, plan.get("C"));
        Assertions.assertTrue(plan.get("A") <= capacities.get("A"));
        Assertions.assertTrue(plan.get("B") <= capacities.get("B"));
        Assertions.assertTrue(plan.get("C") <= capacities.get("C"));
    }

    @Test
    @DisplayName("Round-robin redistributes only into destinations with remaining capacity")
    void testRedistributionWithinCapacity() {
        Map<String, Integer> capacities = Map.of("A", 2, "B", 4, "C", 4);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 20, true, 0);

        Assertions.assertEquals(10, plan.values().stream().mapToInt(Integer::intValue).sum());
        Assertions.assertEquals(2, plan.get("A"));
        Assertions.assertEquals(4, plan.get("B"));
        Assertions.assertEquals(4, plan.get("C"));
    }

    @Test
    @DisplayName("Round-robin start rotates after the previously served destination")
    void testRotatingStart() {
        Map<String, Integer> capacities = Map.of("A", 64, "B", 64, "C", 64);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 2, true, 1);

        Assertions.assertEquals(List.of("B", "C"), plan.keySet().stream().toList());
    }

    @Test
    @DisplayName("Round-robin does not allocate more than the available supply")
    void testNoOverAllocation() {
        Map<String, Integer> capacities = Map.of("A", 3, "B", 10, "C", 10);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 20, true, 0);

        Assertions.assertTrue(plan.values().stream().mapToInt(Integer::intValue).sum() <= 20);
    }

    @Test
    @DisplayName("Non-round-robin preserves destination priority and fills in order")
    void testPriorityOrder() {
        Map<String, Integer> capacities = new LinkedHashMap<>();
        capacities.put("A", 3);
        capacities.put("B", 10);
        capacities.put("C", 10);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B", "C"), capacities, 8, false, 0);

        Assertions.assertEquals(3, plan.get("A"));
        Assertions.assertEquals(5, plan.get("B"));
        Assertions.assertFalse(plan.containsKey("C"));
    }

    @Test
    @DisplayName("No destination capacity means no withdrawal plan")
    void testFullDestinations() {
        Map<String, Integer> capacities = Map.of("A", 0, "B", 0);

        Map<String, Integer> plan =
                CargoNetworkTask.createTransferPlan(List.of("A", "B"), capacities, 64, true, 0);

        Assertions.assertTrue(plan.isEmpty());
    }

    @Test
    @DisplayName("Share calculation handles empty and very large supplies")
    void testShareCalculation() {
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(0, 3));
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(10, 0));
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(-1, 3));
        Assertions.assertEquals(1_073_741_824, CargoNetworkTask.calculateShare(Integer.MAX_VALUE, 2));
        Assertions.assertEquals(Integer.MAX_VALUE, CargoNetworkTask.calculateShare(Integer.MAX_VALUE, 1));
    }
}
