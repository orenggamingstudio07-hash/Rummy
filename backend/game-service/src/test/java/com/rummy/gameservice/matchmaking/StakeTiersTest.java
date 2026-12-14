package com.rummy.gameservice.matchmaking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StakeTiersTest {

    @Test
    void onlyOfferedVariantsStakesAndTableSizesAreAccepted() {
        assertThat(StakeTiers.offeredRuleset("POINTS")).contains("POINTS_13");
        assertThat(StakeTiers.offeredRuleset("GIN_RUMMY")).isEmpty();
        assertThat(StakeTiers.offeredRuleset("NOPE")).isEmpty();

        assertThat(StakeTiers.isOffered("POINTS_13", 80, 2)).isTrue();
        assertThat(StakeTiers.isOffered("POINTS_13", 160, 2)).isTrue();
        assertThat(StakeTiers.isOffered("POINTS_13", 400, 6)).isTrue();
        assertThat(StakeTiers.isOffered("POINTS_13", 800, 2)).isTrue();
        assertThat(StakeTiers.isOffered("POINTS_13", 2000, 6)).isTrue();
        assertThat(StakeTiers.isOffered("POINTS_13", 4000, 6)).isTrue();

        assertThat(StakeTiers.isOffered("POINTS_13", 0, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 4, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 8, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 20, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 40, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 79, 2)).isFalse();
        assertThat(StakeTiers.isOffered("POINTS_13", 80, 4)).isFalse();

        for (String ruleset : new String[]{"POOL_101", "POOL_201", "DEALS_3"}) {
            for (int stake : new int[]{200, 500, 1000, 2000, 5000}) {
                assertThat(StakeTiers.isOffered(ruleset, stake, 2)).as(ruleset + " " + stake).isTrue();
                assertThat(StakeTiers.isOffered(ruleset, stake, 6)).as(ruleset + " " + stake).isTrue();
            }
            for (int badStake : new int[]{0, 25, 50, 80, 100, 120}) {
                assertThat(StakeTiers.isOffered(ruleset, badStake, 2)).as(ruleset + " bad " + badStake).isFalse();
            }
        }

        for (int stake : new int[]{120, 240, 600, 1200, 2400}) {
            assertThat(StakeTiers.isOffered("RUMMY_21", stake, 2)).as("RUMMY_21 " + stake).isTrue();
            assertThat(StakeTiers.isOffered("RUMMY_21", stake, 6)).as("RUMMY_21 " + stake).isTrue();
        }
        for (int badStake : new int[]{0, 25, 50, 80, 100, 200, 5000}) {
            assertThat(StakeTiers.isOffered("RUMMY_21", badStake, 2)).as("RUMMY_21 bad " + badStake).isFalse();
        }
        assertThat(StakeTiers.isOffered("DEALS_2", 4000, 2)).isFalse();
    }

    @Test
    void twoDealsIsHeadsUpOnly() {
        assertThat(StakeTiers.isOffered("DEALS_2", 200, 2)).isTrue();
        assertThat(StakeTiers.isOffered("DEALS_2", 5000, 2)).isTrue();
        assertThat(StakeTiers.isOffered("DEALS_2", 80, 2)).isFalse();
        assertThat(StakeTiers.isOffered("DEALS_2", 100, 2)).isFalse();
        assertThat(StakeTiers.isOffered("DEALS_2", 200, 6)).isFalse();
        assertThat(StakeTiers.isOffered("DEALS_3", 500, 6)).isTrue();
        assertThat(StakeTiers.isOffered("DEALS_3", 500, 2)).isTrue();
    }
}
