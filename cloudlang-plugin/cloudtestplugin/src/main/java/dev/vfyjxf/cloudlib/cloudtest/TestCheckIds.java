package dev.vfyjxf.cloudlib.cloudtest;

import java.util.List;

/**
 * The ids of the checks in this jar. An exemption names one of them, and nothing else.
 *
 * <p>The same list is published as {@code META-INF/cloudtestplugin/checks.txt} so the consuming
 * project's exemption audit can agree with this enum without a second copy; {@code TestCheckIdsTest}
 * fails when the two drift apart.
 */
public final class TestCheckIds {

    public static final String ASSERTS_COMPONENT_STRING = "TestAssertsComponentString";
    public static final String POSITIVE_SIZE_ASSERTION = "TestPositiveSizeAssertion";
    public static final String CONDITIONAL_ASSERTION = "TestConditionalAssertion";
    public static final String INSTANCEOF_ASSERTION = "TestInstanceofAssertion";
    public static final String SELF_PROVING_ASSERTION = "TestSelfProvingAssertion";
    public static final String VACUOUS_STREAM_ASSERTION = "TestVacuousStreamAssertion";
    public static final String ASSERTS_TO_STRING = "TestAssertsToString";
    public static final String ASSERTS_EXCEPTION_MESSAGE = "TestAssertsExceptionMessage";
    public static final String RAW_REFLECTION = "TestRawReflection";
    public static final String NO_EFFECTIVE_ASSERTION = "TestNoEffectiveAssertion";
    public static final String ALLOW_WEAK_TEST_MISUSE = "TestAllowWeakTestMisuse";

    public static final List<String> ALL = List.of(
            ASSERTS_COMPONENT_STRING,
            POSITIVE_SIZE_ASSERTION,
            CONDITIONAL_ASSERTION,
            INSTANCEOF_ASSERTION,
            SELF_PROVING_ASSERTION,
            VACUOUS_STREAM_ASSERTION,
            ASSERTS_TO_STRING,
            ASSERTS_EXCEPTION_MESSAGE,
            RAW_REFLECTION,
            NO_EFFECTIVE_ASSERTION,
            ALLOW_WEAK_TEST_MISUSE);

    private TestCheckIds() {}
}
