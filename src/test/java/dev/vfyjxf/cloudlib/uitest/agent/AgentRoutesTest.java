package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import net.minecraft.client.gui.Font;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The route grammar shared by the tree dump and the inspect service: keys win, an unkeyed sibling
 * is filed under its type and index, and a repeated base is disambiguated with {@code ~n} — with
 * formatting and parsing agreeing in both directions.
 */
class AgentRoutesTest {

    private static final int screenW = 320;
    private static final int screenH = 180;

    @Test
    void aKeyNamesTheChildInsteadOfItsTypeAndIndex() {
        Fixture fixture = fixture();
        assertEquals("/alpha", AgentRoutes.routeOf(fixture.scene, fixture.alpha));
        assertEquals("/Widget#1", AgentRoutes.routeOf(fixture.scene, fixture.unkeyed));
    }

    @Test
    void nestedChildrenJoinFromRootToLeaf() {
        Fixture fixture = fixture();
        assertEquals("", AgentRoutes.routeOf(fixture.scene, fixture.root));
        assertEquals("/panel/inner", AgentRoutes.routeOf(fixture.scene, fixture.inner));
        assertEquals("/panel/Widget#1", AgentRoutes.routeOf(fixture.scene, fixture.groupChild));
    }

    @Test
    void aRepeatedBaseIsDisambiguatedWithATildeCounter() {
        Fixture fixture = fixture();
        assertEquals("/dup", AgentRoutes.routeOf(fixture.scene, fixture.dup1));
        assertEquals("/dup~1", AgentRoutes.routeOf(fixture.scene, fixture.dup2));
        assertEquals("/dup~2", AgentRoutes.routeOf(fixture.scene, fixture.dup3));
    }

    @Test
    void resolveUnderstandsTheSameGrammar() {
        Fixture fixture = fixture();
        assertSame(fixture.root, AgentRoutes.resolve(fixture.scene, ""));
        assertSame(fixture.alpha, AgentRoutes.resolve(fixture.scene, "/alpha"));
        assertSame(fixture.unkeyed, AgentRoutes.resolve(fixture.scene, "/Widget#1"));
        assertSame(fixture.inner, AgentRoutes.resolve(fixture.scene, "/panel/inner"));
        assertSame(fixture.dup3, AgentRoutes.resolve(fixture.scene, "/dup~2"));
    }

    @Test
    void everyWidgetRoundTripsThroughItsRoute() {
        Fixture fixture = fixture();
        for (Widget widget : fixture.all) {
            String route = Objects.requireNonNull(AgentRoutes.routeOf(fixture.scene, widget));
            assertSame(widget, AgentRoutes.resolve(fixture.scene, route), "route " + route);
        }
    }

    @Test
    void anUnknownRouteResolvesToNull() {
        Fixture fixture = fixture();
        assertNull(AgentRoutes.resolve(fixture.scene, "/missing"));
        assertNull(AgentRoutes.resolve(fixture.scene, "/alpha/nope"));
        assertNull(AgentRoutes.resolve(fixture.scene, "/Widget#1/deep"));
        assertNull(AgentRoutes.resolve(fixture.scene, "/"));
        assertNull(AgentRoutes.resolve(fixture.scene, "alpha"));
    }

    @Test
    void aWidgetOutsideTheSceneHasNoRoute() {
        Fixture fixture = fixture();
        assertNull(AgentRoutes.routeOf(fixture.scene, new Widget()));
    }

    private static Fixture fixture() {
        WidgetGroup<Widget> root = new WidgetGroup<>();
        root.useStyle(UIStyles.sizeFull());

        Widget alpha = new Widget();
        alpha.setKey("alpha");
        root.addWidget(alpha);

        Widget unkeyed = new Widget();
        root.addWidget(unkeyed);

        WidgetGroup<Widget> group = new WidgetGroup<>();
        group.setKey("panel");
        Widget inner = new Widget();
        inner.setKey("inner");
        group.addWidget(inner);
        Widget groupChild = new Widget();
        group.addWidget(groupChild);
        root.addWidget(group);

        Widget dup1 = new Widget();
        dup1.setKey("dup");
        Widget dup2 = new Widget();
        dup2.setKey("dup");
        Widget dup3 = new Widget();
        dup3.setKey("dup");
        root.addWidget(dup1);
        root.addWidget(dup2);
        root.addWidget(dup3);

        Scene scene = new Scene(root);
        scene.init();
        scene.mount(SceneContext.create(testSceneHost()));
        scene.setLayoutArea(screenW, screenH);
        scene.stabilize();

        return new Fixture(
                scene,
                root,
                alpha,
                unkeyed,
                group,
                inner,
                groupChild,
                dup1,
                dup2,
                dup3,
                List.of(root, alpha, unkeyed, group, inner, groupChild, dup1, dup2, dup3));
    }

    private static SceneHost testSceneHost() {
        return new SceneHost() {
            @Override
            @SuppressWarnings("NullAway")
            public Font font() {
                return null; // headless — no text measure goes through the host
            }

            @Override
            public int width() {
                return screenW;
            }

            @Override
            public int height() {
                return screenH;
            }
        };
    }

    private record Fixture(
            Scene scene,
            WidgetGroup<Widget> root,
            Widget alpha,
            Widget unkeyed,
            WidgetGroup<Widget> group,
            Widget inner,
            Widget groupChild,
            Widget dup1,
            Widget dup2,
            Widget dup3,
            List<Widget> all) {}
}
