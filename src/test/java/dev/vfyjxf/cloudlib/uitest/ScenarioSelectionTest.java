package dev.vfyjxf.cloudlib.uitest;

import dev.vfyjxf.cloudlib.uitest.api.ScenarioSelection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The selection grammar decides what a run covers, and a grammar that quietly matches nothing looks
 * exactly like a suite that passed, so every term is pinned here.
 */
class ScenarioSelectionTest {

    private static final List<String> smokeTags = List.of("smoke", "ui");
    private static final List<String> plainTags = List.of("render");

    @Test
    void allSelectsEverything() {
        ScenarioSelection all = ScenarioSelection.parse("all", "");
        assertTrue(all.matches("a.b", plainTags, "", String.class));
        assertTrue(all.matches("c.d", plainTags, "group", String.class));
        assertTrue(ScenarioSelection.parse("*", "").matches("anything", List.of(), "", String.class));
    }

    @Test
    void aBareNameMatchesOnlyThatScenario() {
        ScenarioSelection selection = ScenarioSelection.parse("cloudlib.smoke", "");
        assertTrue(selection.matches("cloudlib.smoke", plainTags, "", String.class));
        assertFalse(selection.matches("cloudlib.smoke.extra", plainTags, "", String.class));
        assertFalse(selection.matches("cloudlib.other", plainTags, "", String.class));
    }

    @Test
    void aCommaListOrsItsTerms() {
        ScenarioSelection selection = ScenarioSelection.parse("one,two", "");
        assertTrue(selection.matches("one", List.of(), "", String.class));
        assertTrue(selection.matches("two", List.of(), "", String.class));
        assertFalse(selection.matches("three", List.of(), "", String.class));
    }

    @Test
    void tagGroupAndModTermsReadTheScenario() {
        assertTrue(ScenarioSelection.parse("tag:smoke", "").matches("any", smokeTags, "", String.class));
        assertFalse(ScenarioSelection.parse("tag:missing", "").matches("any", smokeTags, "", String.class));
        assertTrue(ScenarioSelection.parse("group:inworld", "").matches("any", List.of(), "inworld", String.class));
        assertFalse(ScenarioSelection.parse("group:inworld", "").matches("any", List.of(), "", String.class));
        assertTrue(
            ScenarioSelection.parse("mod:cloudlib", "").matches("any", List.of(), "", ScenarioSelectionTest.class)
        );
        assertFalse(ScenarioSelection.parse("mod:cloudlib", "").matches("any", List.of(), "", String.class));
    }

    @Test
    void aRegexTermFindsItsPatternInTheName() {
        ScenarioSelection selection = ScenarioSelection.parse("regex:^cloudlib\\.(smoke|panel)$", "");
        assertTrue(selection.matches("cloudlib.smoke", List.of(), "", String.class));
        assertTrue(selection.matches("cloudlib.panel", List.of(), "", String.class));
        assertFalse(selection.matches("cloudlib.smoke.extra", List.of(), "", String.class));
    }

    @Test
    void theExcludeExpressionSubtracts() {
        ScenarioSelection selection = ScenarioSelection.parse("all", "tag:smoke");
        assertFalse(selection.matches("cloudlib.smoke", smokeTags, "", String.class));
        assertTrue(selection.matches("cloudlib.panel", plainTags, "", String.class));
    }

    @Test
    void anEmptyOrBlankSelectionMatchesNothing() {
        assertTrue(ScenarioSelection.parse("", "").isEmpty());
        assertFalse(ScenarioSelection.parse("", "").matches("anything", List.of(), "", String.class));
        assertTrue(ScenarioSelection.parse(" , ", "").isEmpty());
        assertFalse(ScenarioSelection.parse(" , ", "").matches("anything", List.of(), "", String.class));
    }

    @Test
    void describeKeepsTheIncludeExpressionForTheReport() {
        assertEquals("one,two", ScenarioSelection.parse(" one , two ", "tag:x").describe());
    }
}
