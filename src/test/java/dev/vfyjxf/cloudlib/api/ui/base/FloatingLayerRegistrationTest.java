package dev.vfyjxf.cloudlib.api.ui.base;

import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.taffy.geometry.FloatSize;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FormattedText;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Floating-layer children added after mount: the hit-test render-order pass must not
 * register a child that has no scene yet, while a mounted child keeps being
 * re-registered in parent order so same-zIndex draw and hit order stay unchanged.
 */
class FloatingLayerRegistrationTest {

    private static final int screenW = 200;
    private static final int screenH = 200;

    @Test
    void hitTestBeforeFloatingChildMountsDoesNotThrow() throws Exception {
        Fixture fixture = new Fixture();
        Widget popup = fixture.floating(40, 40);
        fixture.root.addWidget(popup);

        assertFalse(popup.lifecycle().mounted(), "the child is queued until the next rebuild");
        assertNull(popup.scene, "a created child has no scene yet");

        assertDoesNotThrow(() -> fixture.scene.hitTest(20, 20));
        assertNotSame(popup, fixture.scene.hitTest(20, 20), "a pending child must not receive input");

        fixture.scene.stabilize();
        assertTrue(popup.lifecycle().mounted());
        assertSame(fixture.scene, popup.scene);
        assertEquals(1, layer(fixture.scene, SceneLayer.floating).stream().filter(popup::equals).count());
    }

    @Test
    void mountedFloatingChildRegistersOnceAndIsHitInside() throws Exception {
        Fixture fixture = new Fixture();
        Widget popup = fixture.floating(40, 40);
        fixture.root.addWidget(popup);
        fixture.scene.stabilize();
        popup.viewport().setLayout(10, 10);

        assertSame(popup, fixture.scene.hitTest(20, 20), "the mounted floating child is hit inside its bounds");
        assertEquals(1, layer(fixture.scene, SceneLayer.floating).stream().filter(popup::equals).count());

        fixture.scene.stabilize();
        assertEquals(
            1,
            layer(fixture.scene, SceneLayer.floating).stream().filter(popup::equals).count(),
            "settling must not duplicate the layer seat"
        );
        assertSame(popup, fixture.scene.hitTest(20, 20));
    }

    @Test
    void sameZIndexFloatingOrderIsPreservedAcrossCacheInvalidation() throws Exception {
        Fixture fixture = new Fixture();
        WidgetGroup<Widget> parentA = fixture.group(screenW, screenH);
        WidgetGroup<Widget> parentB = fixture.group(10, 10);
        fixture.root.addWidget(parentA);
        fixture.root.addWidget(parentB);
        fixture.scene.stabilize();
        parentA.viewport().setLayout(0, 0);
        parentB.viewport().setLayout(180, 180);

        Widget floatingA = fixture.floating(40, 40);
        Widget floatingB = fixture.floating(40, 40);
        parentA.addWidget(floatingA);
        parentB.addWidget(floatingB);
        fixture.scene.stabilize();
        floatingA.viewport().setLayout(10, 10);
        floatingB.viewport().setLayout(10, 10);

        assertEquals(List.of(floatingA, floatingB), layer(fixture.scene, SceneLayer.floating));
        assertSame(floatingB, fixture.scene.hitTest(20, 20), "the later layer seat draws and hits on top");

        parentA.markChildrenOrderDirty();
        fixture.scene.hitTest(150, 150);

        assertEquals(List.of(floatingB, floatingA), layer(fixture.scene, SceneLayer.floating));
        assertSame(floatingA, fixture.scene.hitTest(20, 20), "re-registration in parent order makes A the top seat");
    }

    @Test
    void aChildClaimingAnotherSceneStillSurfacesTheLayerGuard() throws Exception {
        Fixture fixture = new Fixture();
        Fixture foreign = new Fixture();
        Widget popup = fixture.floating(40, 40);
        fixture.root.addWidget(popup);
        popup.scene = foreign.scene;

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> fixture.scene.hitTest(20, 20));
        assertEquals("Widget must be mounted to this scene", error.getMessage());
    }

    private static List<Widget> layer(Scene scene, SceneLayer layer) throws Exception {
        Field field = Scene.class.getDeclaredField("extraLayers");
        field.setAccessible(true);
        Map<?, ?> layers = (Map<?, ?>) field.get(scene);
        Object widgets = layers.get(layer);
        return widgets == null ? List.of() : List.copyOf((List<? extends Widget>) widgets);
    }

    private static final class Fixture {

        final WidgetGroup<Widget> root = new WidgetGroup<>();
        final Scene scene;

        Fixture() {
            root.useStyle(UIStyles.sizeFull());
            scene = new Scene(root);
            scene.init();
            scene.mount(SceneContext.create(host()));
            scene.setLayoutArea(screenW, screenH);
            scene.stabilize();
        }

        Widget floating(int width, int height) {
            Widget widget = new Widget();
            widget.useStyle(UIStyles.positionAbsolute());
            widget.setCoordinateSpace(CoordinateSpace.scene);
            widget.setSceneLayer(SceneLayer.floating);
            widget.onMount(
                (scene, context, handle) -> scene.layoutTree()
                        .setMeasureFunc(widget.nodeId(), (style, availableSpace) -> new FloatSize(width, height))
            );
            return widget;
        }

        WidgetGroup<Widget> group(int width, int height) {
            WidgetGroup<Widget> group = new WidgetGroup<>();
            group.useStyle(UIStyles.positionAbsolute());
            group.onMount(
                (scene, context, handle) -> scene.layoutTree()
                        .setMeasureFunc(group.nodeId(), (style, availableSpace) -> new FloatSize(width, height))
            );
            return group;
        }

        private static SceneHost host() {
            Font font = new Font(location -> null, false) {
                @Override
                public int width(String text) {
                    return text.length() * 6;
                }

                @Override
                public int width(FormattedText text) {
                    return width(text.getString());
                }
            };
            return new SceneHost() {
                @Override
                public Font font() {
                    return font;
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
    }
}
