package dev.vfyjxf.cloudlib.uitest.agent.debug;

/**
 * The mapping from the class glob a caller writes to the pattern a JDI class filter takes, plus the
 * event-side name match ({@link #matches}) used where a JDI pattern cannot go — an exception
 * probe's thrown-TYPE filter, which a JDI pattern would wrongly apply to the throw location's
 * class.
 *
 * <p><b>Why a bare name becomes a substring.</b> JDI matches a class name against a pattern in which
 * {@code *} is a wildcard. A caller who writes {@code com.foo.*} means a package and gets exactly
 * that pattern; a caller who writes {@code Foo} — a simple name, or a fragment of a nested class —
 * means "any class whose name carries this", which is what {@code *Foo*} expresses. Making the
 * second case an exact match instead would silently arm a filter on a class no loaded type is named,
 * and an exception probe that never fires is indistinguishable from one that found no exception.
 *
 * <p>The class exists on its own rather than as a private helper of {@link DebugProbes} because
 * {@code DebugProbes} references JDI types and can only be loaded where the {@code jdk.jdi} module
 * is — see the module rule {@code DebugServiceImpl}'s javadoc owns. This mapping is plain text, so
 * it stays reachable (and testable) on a JVM without that module.
 */
final class ClassGlob {

    /** The wildcard JDI class filters and callers both spell with an asterisk. */
    static final char wildcard = '*';

    private ClassGlob() {}

    /**
     * The JDI class-filter pattern for {@code glob}: the glob itself when it already carries a
     * wildcard, otherwise the glob wrapped so it matches any class whose name contains it.
     *
     * @param glob a non-blank class glob — a caller's blank value is rejected before this, because a
     *     blank pattern has no meaning as a filter
     */
    static String jdiPattern(String glob) {
        String trimmed = glob.trim();
        return trimmed.indexOf(wildcard) < 0 ? wildcard + trimmed + wildcard : trimmed;
    }

    /**
     * Whether {@code className} matches {@code glob} under the same rules {@link #jdiPattern}
     * encodes in a pattern: a bare fragment is a substring test, a leading {@code *} a suffix
     * test, a trailing {@code *} a prefix test, both a contains test, and a lone {@code *}
     * matches everything.
     *
     * <p>This exists because JDI cannot do it: a pattern filter on an {@code ExceptionRequest}
     * restricts the class of the throw LOCATION, not the thrown type — so exception-class
     * selection happens here, on the event, when the VM cannot be given an exact loaded type.
     */
    static boolean matches(String glob, String className) {
        String trimmed = glob.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        boolean leading = trimmed.charAt(0) == wildcard;
        boolean trailing = trimmed.length() > 1 && trimmed.charAt(trimmed.length() - 1) == wildcard;
        if (trimmed.length() == 1 && leading) {
            return true;
        }
        String core = trimmed.substring(leading ? 1 : 0, trimmed.length() - (trailing ? 1 : 0));
        if (leading && trailing) {
            return className.contains(core);
        }
        if (leading) {
            return className.endsWith(core);
        }
        if (trailing) {
            return className.startsWith(core);
        }
        return className.contains(trimmed);
    }
}
