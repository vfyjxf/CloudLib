package dev.vfyjxf.cloudlib.uitest.agent.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The glob-to-JDI-pattern mapping of {@link ClassGlob}, which the exception probe's class filter is
 * built from. The mapping is pure text, so it is pinned here rather than through a live JDI session:
 * a pattern that is subtly wrong does not fail to attach, it silently arms a filter no class name
 * ever matches, and the probe then looks exactly like one that found no exception.
 */
class ClassGlobTest {

    @Test
    void aWildcardGlobIsPassedThroughUnchanged() {
        assertEquals("com.foo.*", ClassGlob.jdiPattern("com.foo.*"));
        assertEquals("com.foo.Bar*", ClassGlob.jdiPattern("com.foo.Bar*"));
        assertEquals("*com.foo.Bar", ClassGlob.jdiPattern("*com.foo.Bar"));
        assertEquals("*", ClassGlob.jdiPattern("*"));
    }

    @Test
    void anInfixWildcardIsPassedThroughToo() {
        assertEquals("com.*.Bar", ClassGlob.jdiPattern("com.*.Bar"));
    }

    @Test
    void aGlobWithoutAWildcardBecomesASubstringPattern() {
        assertEquals("*Foo*", ClassGlob.jdiPattern("Foo"));
        assertEquals("*com.foo.Bar*", ClassGlob.jdiPattern("com.foo.Bar"));
        assertEquals("*Bar$Inner*", ClassGlob.jdiPattern("Bar$Inner"));
    }

    @Test
    void surroundingWhitespaceIsTrimmed() {
        assertEquals("*Foo*", ClassGlob.jdiPattern("  Foo  "));
        assertEquals("com.foo.*", ClassGlob.jdiPattern(" com.foo.* "));
    }

    @Test
    void matchesBareFragmentIsSubstring() {
        assertTrue(ClassGlob.matches("NullPointerException", "java.lang.NullPointerException"));
        assertTrue(ClassGlob.matches("NullPointer", "java.lang.NullPointerException"));
        assertFalse(ClassGlob.matches("IllegalState", "java.lang.NullPointerException"));
    }

    @Test
    void matchesAnchoredWildcards() {
        assertTrue(ClassGlob.matches("java.lang.*", "java.lang.NullPointerException"));
        assertFalse(ClassGlob.matches("java.lang.*", "com.foo.BarException"));
        assertTrue(ClassGlob.matches("*Exception", "java.lang.NullPointerException"));
        assertFalse(ClassGlob.matches("*Exception", "java.lang.Error"));
        assertTrue(ClassGlob.matches("*NullPointer*", "java.lang.NullPointerException"));
        assertTrue(ClassGlob.matches("*", "anything.AtAll"));
    }

    @Test
    void matchesRejectsBlankAndToleratesWhitespace() {
        assertFalse(ClassGlob.matches("", "java.lang.Object"));
        assertTrue(ClassGlob.matches("  *Exception  ", "java.lang.NullPointerException"));
    }
}
