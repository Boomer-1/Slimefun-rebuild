package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TestCargoNetworkTask {

    @Test
    @DisplayName("Round-robin divides supply evenly across remaining output nodes")
    void testEvenDistribution() {
        Assertions.assertEquals(4, CargoNetworkTask.calculateShare(10, 3));
        Assertions.assertEquals(3, CargoNetworkTask.calculateShare(6, 2));
        Assertions.assertEquals(3, CargoNetworkTask.calculateShare(3, 1));
    }

    @Test
    @DisplayName("Round-robin redistributes items a previous node could not accept")
    void testRedistributionAfterPartialInsertion() {
        int remainingItems = 10;

        int firstShare = CargoNetworkTask.calculateShare(remainingItems, 3);
        remainingItems -= 2;

        int secondShare = CargoNetworkTask.calculateShare(remainingItems, 2);
        remainingItems -= secondShare;

        int thirdShare = CargoNetworkTask.calculateShare(remainingItems, 1);

        Assertions.assertEquals(4, firstShare);
        Assertions.assertEquals(4, secondShare);
        Assertions.assertEquals(4, thirdShare);
        Assertions.assertEquals(0, remainingItems - thirdShare);
    }

    @Test
    @DisplayName("Round-robin reuses earlier nodes when the final node cannot accept items")
    void testRedistributionToEarlierNodes() {
        int remainingItems = 10;

        int firstNodeShare = CargoNetworkTask.calculateShare(remainingItems, 3);
        remainingItems -= firstNodeShare;

        int secondNodeShare = CargoNetworkTask.calculateShare(remainingItems, 2);
        remainingItems -= secondNodeShare;

        // The final node cannot accept its share, so the next pass uses the two
        // nodes that accepted their full shares in the first pass.
        int firstNodeSecondShare = CargoNetworkTask.calculateShare(remainingItems, 2);
        remainingItems -= firstNodeSecondShare;

        int secondNodeSecondShare = CargoNetworkTask.calculateShare(remainingItems, 1);
        remainingItems -= secondNodeSecondShare;

        Assertions.assertEquals(6, firstNodeShare + firstNodeSecondShare);
        Assertions.assertEquals(4, secondNodeShare + secondNodeSecondShare);
        Assertions.assertEquals(0, remainingItems);
    }

    @Test
    @DisplayName("Round-robin handles empty supply and no remaining nodes")
    void testEmptyDistribution() {
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(0, 3));
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(10, 0));
        Assertions.assertEquals(0, CargoNetworkTask.calculateShare(-1, 3));
    }

    @Test
    @DisplayName("Round-robin share calculation does not overflow for large supplies")
    void testLargeSupply() {
        Assertions.assertEquals(1_073_741_824, CargoNetworkTask.calculateShare(Integer.MAX_VALUE, 2));
        Assertions.assertEquals(Integer.MAX_VALUE, CargoNetworkTask.calculateShare(Integer.MAX_VALUE, 1));
    }
}
