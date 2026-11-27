package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.List;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AnnotationTree;
import com.sun.tools.javac.code.Symbol;

/**
 * {@code @AllowWeakTest} is the only exit from these checks, and it has to earn the exemption: a
 * reason of at least twenty whitespace-separated printable ASCII words, and a {@code rules} list that
 * names the checks it covers.
 *
 * <p>The word count is computed here so the message can state it. A {@code @SuppressWarnings} that
 * names one of the checks is refused as well: an exemption that is invisible in review is not an
 * exemption.
 */
@BugPattern(summary = "An @AllowWeakTest declaration does not meet the bar, or a check id is being suppressed",
        severity = ERROR, suppressionAnnotations = {})
public final class TestAllowWeakTestMisuse extends TestBugChecker implements BugChecker.AnnotationTreeMatcher {

    private static final int REQUIRED_WORDS = 20;
    private static final int PRINTABLE_FIRST = 0x20;
    private static final int PRINTABLE_LAST = 0x7E;

    @Override
    public Description matchAnnotation(AnnotationTree tree, VisitorState state) {
        Symbol symbol = ASTHelpers.getSymbol(tree.getAnnotationType());
        if (symbol == null) {
            return Description.NO_MATCH;
        }
        String name = symbol.getQualifiedName().toString();
        if (TestCheckSupport.ALLOW_WEAK_TEST.equals(name)) {
            return checkAllowance(tree);
        }
        if ("java.lang.SuppressWarnings".equals(name)) {
            return checkSuppressWarnings(tree);
        }
        return Description.NO_MATCH;
    }

    private Description checkAllowance(AnnotationTree tree) {
        String reason = TestCheckSupport.reason(tree);
        if (reason == null) {
            return violation(tree,
                    "@AllowWeakTest 的 reason 必须是编译期可读的字符串字面量：实际拿不到，需要 20 个英文词。");
        }
        int words = countWords(reason);
        if (words < REQUIRED_WORDS) {
            return violation(tree, "@AllowWeakTest 的 reason 实际 " + words + " 词 / 需要 "
                    + REQUIRED_WORDS + " 词，并且只能使用可打印 ASCII；请把为什么不能正常断言写满二十个英文词。");
        }
        for (int index = 0; index < reason.length(); index++) {
            char character = reason.charAt(index);
            if (character < PRINTABLE_FIRST || character > PRINTABLE_LAST) {
                return violation(tree, "@AllowWeakTest 的 reason 含不可打印字符（第 " + (index + 1)
                        + " 个字符）：实际 " + words + " 词 / 需要 " + REQUIRED_WORDS + " 个纯 ASCII 词。");
            }
        }
        List<String> rules = TestCheckSupport.ruleNames(tree);
        if (rules.isEmpty()) {
            return violation(tree, "@AllowWeakTest 的 rules 必须点名被豁免的检查，空列表不是通配：需要 "
                    + REQUIRED_WORDS + " 词理由加具体检查名。");
        }
        for (String rule : rules) {
            if (!TestCheckIds.ALL.contains(rule)) {
                return violation(tree, "@AllowWeakTest 的 rules 里的 " + rule
                        + " 不是本检查集的 id：改成 " + TestCheckIds.ASSERTS_COMPONENT_STRING
                        + " 这类已发布的 id。");
            }
        }
        return Description.NO_MATCH;
    }

    private Description checkSuppressWarnings(AnnotationTree tree) {
        for (String value : TestCheckSupport.stringValues(tree)) {
            if (TestCheckIds.ALL.contains(value)) {
                return violation(tree, "@SuppressWarnings(" + value
                        + ") 不是本检查集的出口：改用 @AllowWeakTest，写清 20 词理由并点名该检查，"
                        + "在评审里可见。");
            }
        }
        return Description.NO_MATCH;
    }

    private static int countWords(String text) {
        String trimmed = text.trim();
        return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    }
}
