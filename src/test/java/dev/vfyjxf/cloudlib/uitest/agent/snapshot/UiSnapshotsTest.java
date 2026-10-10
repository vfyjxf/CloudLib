package dev.vfyjxf.cloudlib.uitest.agent.snapshot;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The snapshot store without a client: the per-scope names, the overwrite rule, the isolation terms
 * every read and remove obeys, and the reap that takes a scope's snapshots with it.
 *
 * <p>The store draws scopes from the process-wide {@link AgentServices#scopes()}, exactly as the
 * debug service does, so the tests open and close real scopes on that registry and
 * {@link #closeOpenScopes()} empties it afterwards, which is what keeps the assertions independent
 * of the order JUnit picks. {@code scenario:cloudlib.agentUiSnapshot} pins the same rules over
 * HTTP, including the one thing a store has no way to show: a scope token the caller must carry.
 */
class UiSnapshotsTest {

    private final UiSnapshots store = new UiSnapshots();

    /** Leaves the shared registry empty, so a test never inherits another test's open scope. */
    @AfterEach
    void closeOpenScopes() {
        AgentScopes scopes = AgentServices.scopes();
        for (AgentScopes.Scope scope : scopes.list()) {
            scopes.close(scope.id(), scope.token());
        }
    }

    @Test
    void autoNamesCountUpPerScopeAndTheReplyCarriesTheTickAndWidgetCount() {
        AgentScopes.Scope scope = AgentServices.scopes().open("A", null);

        JsonObject first = data(store.save(AgentScopes.defaultScope, null, tree(3), 7));
        assertEquals("snap-1", first.get("name").getAsString());
        assertEquals(7L, first.get("tick").getAsLong());
        assertEquals(3, first.get("widgets").getAsInt());

        JsonObject second = data(store.save(AgentScopes.defaultScope, null, tree(3), 8));
        assertEquals("snap-2", second.get("name").getAsString());

        JsonObject other = data(store.save(scope.id(), null, tree(1), 9));
        assertEquals("snap-1", other.get("name").getAsString(), "the counter is per scope, not global");
    }

    @Test
    void anExplicitBlankNameFallsBackToTheNextAutoName() {
        JsonObject named = data(store.save(AgentScopes.defaultScope, "view", tree(1), 1));
        assertEquals("view", named.get("name").getAsString());

        JsonObject blank = data(store.save(AgentScopes.defaultScope, "  ", tree(1), 2));
        assertEquals("snap-1", blank.get("name").getAsString());
    }

    @Test
    void reUsingANameReplacesTheEarlierSnapshotInPlace() {
        store.save(AgentScopes.defaultScope, "view", tree(1), 1);
        store.save(AgentScopes.defaultScope, "other", tree(1), 2);
        store.save(AgentScopes.defaultScope, "view", tree(2), 3);

        JsonArray list = listArray(store.list(AgentScopes.defaultScope));
        assertEquals(2, list.size(), "a re-capture must not add a second entry");
        assertEquals("other", list.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("view", list.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals(2, list.get(1).getAsJsonObject().get("widgets").getAsInt());
        assertEquals(2, store.count(AgentScopes.defaultScope));
    }

    @Test
    void aSnapshotOfAnotherScopeIsInvisibleAndItsNameReadsAsNotFound() {
        AgentScopes.Scope a = AgentServices.scopes().open("A", null);
        AgentScopes.Scope b = AgentServices.scopes().open("B", null);
        store.save(a.id(), "view", tree(1), 1);

        assertEquals(1, store.count(a.id()));
        assertEquals(0, store.count(b.id()));
        assertEquals(0, listArray(store.list(b.id())).size());

        assertEquals(AgentErrors.notFound, store.diff(b.id(), "view", "view").errorCode());
        assertEquals(AgentErrors.notFound, store.remove(b.id(), "view").errorCode());
        assertEquals(1, store.count(a.id()), "a foreign remove must not have deleted anything");

        assertTrue(store.diff(a.id(), "view", "view").ok());
    }

    @Test
    void aMissingNameReadsAsNotFoundOnEveryRoute() {
        store.save(AgentScopes.defaultScope, "view", tree(1), 1);

        assertEquals(AgentErrors.notFound, store.diff(AgentScopes.defaultScope, "view", "gone").errorCode());
        assertEquals(AgentErrors.notFound, store.diff(AgentScopes.defaultScope, "gone", "view").errorCode());
        assertEquals(AgentErrors.notFound, store.remove(AgentScopes.defaultScope, "gone").errorCode());
        assertEquals(AgentErrors.notFound, store.remove(AgentScopes.defaultScope, "snap-1").errorCode());
    }

    @Test
    void theDefaultScopeIsAlwaysAcceptedAndANamedOneNeedsItsToken() {
        AgentScopes.Scope scope = AgentServices.scopes().open("A", null);

        assertEquals(AgentScopes.defaultScope, store.scopeOrNull(null, null));
        assertEquals(AgentScopes.defaultScope, store.scopeOrNull(AgentScopes.defaultScope, "anything"));
        assertEquals(scope.id(), store.scopeOrNull(scope.id(), scope.token()));
        assertNull(store.scopeOrNull(scope.id(), "wrong"));
        assertNull(store.scopeOrNull(scope.id(), null));
        assertNull(store.scopeOrNull(9_999, scope.token()));
    }

    @Test
    void closingAScopeTakesItsSnapshotsWithIt() {
        AgentScopes scopes = AgentServices.scopes();
        AgentScopes.Scope scope = scopes.open("A", null);
        store.save(scope.id(), "view", tree(1), 1);
        store.save(AgentScopes.defaultScope, "view", tree(1), 1);
        assertEquals(1, store.count(scope.id()));

        assertNotNull(scopes.close(scope.id(), scope.token()));

        assertEquals(0, store.count(scope.id()));
        assertEquals(1, store.count(AgentScopes.defaultScope), "the reap must not touch another scope");
    }

    @Test
    void anExpiredScopeIsReapedByTheTickHarvest() throws InterruptedException {
        AgentScopes scopes = AgentServices.scopes();
        AgentScopes.Scope lapsed = scopes.open("lapsed", 1);
        AgentScopes.Scope eternal = scopes.open("eternal", 0);
        store.save(lapsed.id(), "view", tree(1), 1);
        store.save(eternal.id(), "view", tree(1), 1);

        Thread.sleep(1_100L);
        scopes.expireAll();

        assertEquals(0, store.count(lapsed.id()));
        assertEquals(1, store.count(eternal.id()));
    }

    @Test
    void removeByScopeReportsWhatItDeleted() {
        AgentScopes.Scope scope = AgentServices.scopes().open("A", null);
        store.save(scope.id(), "one", tree(1), 1);
        store.save(scope.id(), "two", tree(1), 2);
        store.save(AgentScopes.defaultScope, "mine", tree(1), 3);

        assertEquals(2, store.removeByScope(scope.id()));
        assertEquals(0, store.count(scope.id()));
        assertEquals(1, store.count(AgentScopes.defaultScope));
        assertEquals(0, store.removeByScope(scope.id()), "a second reap finds nothing to delete");
    }

    @Test
    void theDiffNamesBothSidesAndComparesTheStoredTrees() {
        store.save(AgentScopes.defaultScope, "a", label("before"), 1);
        store.save(AgentScopes.defaultScope, "b", label("after"), 2);

        JsonObject diff = data(store.diff(AgentScopes.defaultScope, "a", "b"));
        assertEquals("a", diff.get("a").getAsString());
        assertEquals("b", diff.get("b").getAsString());
        assertEquals(1, diff.getAsJsonArray("changed").size());
        assertEquals("text", diff.getAsJsonArray("changed").get(0).getAsJsonObject().get("field").getAsString());
    }

    @Test
    void removingASnapshotLeavesTheOthersAlone() {
        store.save(AgentScopes.defaultScope, "a", tree(1), 1);
        store.save(AgentScopes.defaultScope, "b", tree(1), 2);

        JsonObject removed = data(store.remove(AgentScopes.defaultScope, "a"));
        assertTrue(removed.get("removed").getAsBoolean());
        assertEquals("a", removed.get("name").getAsString());
        assertEquals(1, store.count(AgentScopes.defaultScope));
        assertFalse(store.diff(AgentScopes.defaultScope, "a", "b").ok());
    }

    // region helpers

    private static JsonObject data(@Nullable AgentResult result) {
        AgentResult actual = Objects.requireNonNull(result, "expected a result");
        assertTrue(actual.ok(), () -> "expected an ok result, got " + describe(actual));
        return Objects.requireNonNull(actual.data(), "an ok result carries the payload");
    }

    private static JsonArray listArray(@Nullable AgentResult result) {
        return data(result).getAsJsonArray("snapshots");
    }

    private static String describe(@Nullable AgentResult result) {
        return result == null ? "no result" : result.errorCode() + ": " + result.errorMessage();
    }

    /** A tree of {@code widgets} nodes in a single chain, so the stored widget count is exact. */
    private static JsonObject tree(int widgets) {
        JsonObject node = new JsonObject();
        node.addProperty("type", widgets > 1 ? "ColumnWidget" : "LabelWidget");
        node.add("key", JsonNull.INSTANCE);
        node.addProperty("route", "");
        node.add("categories", new JsonObject());
        if (widgets > 1) {
            JsonArray children = new JsonArray();
            children.add(tree(widgets - 1));
            node.add("children", children);
        } else {
            node.add("children", new JsonArray());
        }
        return node;
    }

    /** One label whose {@code data.text} is {@code text}, as the serializer would write it. */
    private static JsonObject label(String text) {
        JsonObject node = tree(1);
        JsonObject group = new JsonObject();
        group.addProperty("text", text);
        node.getAsJsonObject("categories").add("data", group);
        return node;
    }

    // endregion
}
