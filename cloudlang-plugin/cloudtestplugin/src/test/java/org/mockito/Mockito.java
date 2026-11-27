package org.mockito;

/** Test fixture: the Mockito entry point these checks resolve. */
public final class Mockito {

    private Mockito() {}

    public static <T> T verify(T mock) {
        return mock;
    }
}
