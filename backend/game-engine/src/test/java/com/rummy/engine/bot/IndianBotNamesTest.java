package com.rummy.engine.bot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IndianBotNamesTest {

    @Test
    @DisplayName("Men-only bot name pool should contain unique valid entries without girl names")
    void testMaleOnlyPoolIntegrity() {
        List<String> all = IndianBotNames.all();
        assertThat(all).hasSizeGreaterThanOrEqualTo(700);
        assertThat(IndianBotNames.size()).isEqualTo(all.size());

        Set<String> seenLower = new HashSet<>();
        for (String name : all) {
            assertThat(name).isNotBlank();
            assertThat(name.length()).isLessThanOrEqualTo(24);
            assertThat(seenLower.add(name.toLowerCase()))
                    .as("Duplicate name in pool: %s", name)
                    .isTrue();
        }

        // Spot check both men's real names and men's handles from the curated pool
        assertThat(all).contains("Kevin Varghese", "Satyajit Kar", "Vikram Dutta", "rohan_47", "412_rahul");

        // Spot check old girl names and female/unisex entries are strictly excluded
        assertThat(all).doesNotContain(
                "Ananya Sharma", "Priya Verma", "Pooja Patel", "Neha Singh", "Isha Iyer",
                "Ishanvi Kannan", "Ritu Goda", "Mythili Dave", "Charvi", "Anupama",
                "kiran_501", "gurpreet92", "jaspreet_91", "harpreet_118", "45_gurpreet", "jasmeet_83"
        );
    }

    @Test
    @DisplayName("nextUnique should never reuse taken names and boyAvatarFor always picks male avatars")
    void testUniqueAndBoyAvatarFor() {
        Set<String> used = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String picked = IndianBotNames.nextUnique(used);
            assertThat(picked).isNotBlank();
            String avatarId = IndianBotNames.boyAvatarFor(picked);
            assertThat(avatarId).matches("^boy-(0[1-9]|1[0-5])$");
            assertThat(avatarId).doesNotContain("girl");
        }
        assertThat(used).hasSize(100);
    }
}
