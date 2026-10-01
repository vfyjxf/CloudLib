package dev.vfyjxf.cloudlib.uitest.api;

import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;

import java.util.List;

/**
 * Resolves a scripted step's target to mounted widgets.
 *
 * <p>Resolution happens at step time, inside the frame, so a tree that was laid out by the previous
 * frame is what a step sees. Selectors are deliberately simple: a step that resolves to zero or to
 * more than one widget fails loudly rather than guessing.
 */
public interface WidgetSelector {

    /** The matching widgets, in tree order. */
    List<Widget> find(Scene scene);

    /** How to name this selector in a report or a failure message. */
    String describe();
}
