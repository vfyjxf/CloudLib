package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.Tree;

/**
 * The one exit from these checks: a {@code @AllowWeakTest} on the enclosing method or class whose
 * {@code rules} list names this check. Everything else, including any {@code @SuppressWarnings}
 * spelling of a check id, is refused by {@link TestAllowWeakTestMisuse}.
 */
public abstract class TestBugChecker extends BugChecker {

    protected final boolean exempted(String checkId, VisitorState state) {
        return TestCheckSupport.isExempt(checkId, state);
    }

    protected final Description violation(Tree tree, String message) {
        return buildDescription(tree).setMessage(message).build();
    }
}
