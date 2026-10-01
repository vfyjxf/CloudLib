package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The golden-image cycle: capture an element, compare it with a committed baseline, and report the
 * comparison as a check.
 *
 * <p>The captured element is the whole screen, painted by a widget that draws nothing but three
 * fixed rectangles. That is deliberate: the element crop extends two GUI units past the widget, so
 * anything not covered by the widget would be the world behind it and the baseline would encode
 * today's spawn instead of the widget. A full-screen opaque pattern leaves no such pixel.
 *
 * <p>Tolerance is zero on both axes, which is only meaningful because the image is synthetic. The
 * baseline is committed under {@code src/uitest/resources/uitest/golden}, like the tree baseline,
 * because the run output directory is deleted before every run; a recorded copy alone would not
 * survive to the run that has to verify it.
 *
 * <p>The baseline is a framebuffer capture, so it is tied to the render target's pixel size, which
 * is the pinned window size times the display's device-pixel ratio: on a HiDPI display the committed
 * image is 2560x1440. The environment block in the report records that size, and a run on a
 * different display reports a size change rather than pretending the images matched.
 */
@ClientScenario(
    name = "cloudlib.goldenImage",
    group = "suite",
    tags = {"suite"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class GoldenImageScenario {

    private static final String patternKey = "cloudlib.uitest.goldenPattern";

    /** The capture label, which is also the baseline's file name. */
    private static final String label = "pattern";

    public void define(ScenarioBuilder build) {
        build.guiScale(2).log("goldenImage: capture a synthetic element and diff it against the baseline")
                .openScreen(GoldenScreen::new).awaitScreen(GoldenScreen.class).checkExists(Selectors.byKey(patternKey))
                .frames(2).screenshotElement(Selectors.byKey(patternKey), label).frames(2).checkCaptured(label)
                .goldenImage(label, 0.0, 0.0).teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /**
     * One opaque pattern widget filling the whole screen, so the element crop is exactly the frame
     * and every captured pixel is one this widget painted.
     */
    static final class GoldenScreen extends BasicScreen {

        GoldenScreen() {
            PatternWidget pattern = new PatternWidget();
            pattern.setKey(patternKey);
            pattern.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
            mainGroup().addWidget(pattern);
        }
    }

    /** Three fixed rectangles: deterministic, opaque and not a single flat colour. */
    static final class PatternWidget extends Widget {

        private static final int background = 0xFF101820;

        private static final int accent = 0xFF40C0FF;

        private static final int highlight = 0xFFFF8040;

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            canvas.fill(0, 0, width(), height(), background);
            canvas.fill(10, 10, 80, 24, accent);
            canvas.fill(20, 44, 60, 60, highlight);
        }
    }
}
