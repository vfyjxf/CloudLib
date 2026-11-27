package org.assertj.core.api;

/** Test fixture: an AssertJ assertion object. */
public class ObjectAssert<T> {

    private final T actual;

    public ObjectAssert(T actual) {
        this.actual = actual;
    }

    public ObjectAssert<T> isEqualTo(Object expected) {
        return this;
    }

    public ObjectAssert<T> isNotEmpty() {
        return this;
    }

    public ObjectAssert<T> containsExactly(Object... expected) {
        return this;
    }
}
