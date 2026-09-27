package dev.vfyjxf.cloudlib.api.network.expose.subscription;

/**
 * The typed identity of what a subscription is about: a kind and the locator it read. The kind fixes
 * the locator's type, so this layer never handles a raw locator — the wire carries a kind id and the
 * kind's own bytes apart, and only the frames ever see those bytes.
 *
 * @param kind    the kind of subject
 * @param locator what the kind reads to name the subject
 * @param <S>     the locator type
 */
public record ExposeSubject<S>(ExposeKind<S> kind, S locator) {

    /**
     * @param kind    the kind of the subject
     * @param locator the locator of the subject
     * @param <S>     the locator type
     * @return a subject identity
     */
    public static <S> ExposeSubject<S> of(ExposeKind<S> kind, S locator) {
        return new ExposeSubject<>(kind, locator);
    }
}
