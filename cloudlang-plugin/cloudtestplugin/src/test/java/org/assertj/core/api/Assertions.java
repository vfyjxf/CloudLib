package org.assertj.core.api;

/** Test fixture: only the entry point these checks resolve. */
public final class Assertions {

    private Assertions() {}

    public static <T> ObjectAssert<T> assertThat(T actual) {
        return new ObjectAssert<>(actual);
    }
}
