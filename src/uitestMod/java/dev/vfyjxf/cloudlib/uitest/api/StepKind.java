package dev.vfyjxf.cloudlib.uitest.api;

/**
 * What a step does. Carried on the step report so a run's shape is readable without replaying it.
 *
 * <p>Constants are lowerCamelCase because this repository's style gate rejects UPPER_SNAKE enum
 * constants.
 */
public enum StepKind {

    // region world and server
    /** Place one block on the integrated server. */
    setBlock,
    /** Fill a box with one block. */
    fill,
    /** Replace a box with air. */
    clearArea,
    /** Mutate a block entity on the server thread. */
    withBlockEntity,
    /** Move the local player. */
    teleportPlayer,
    /** Aim the local player. */
    yawPitch,
    /** Put an item in the local player's inventory. */
    giveItem,
    /** Run a server command. */
    runCommand,
    /** Let the integrated server tick a fixed number of times. */
    serverTicks,
    /** Wait for a client chunk to load. */
    awaitClientChunk,
    /** Wait for a client block entity to appear. */
    awaitClientBlockEntity,
    // endregion

    // region screens
    /** Show a screen. */
    openScreen,
    /** Wait for a screen of a given type to be shown. */
    awaitScreen,
    /** Close whatever screen is shown. */
    closeScreen,
    // endregion

    // region input
    /** Move the scripted pointer onto a widget. */
    hover,
    /** Left click a widget. */
    click,
    /** Right click a widget. */
    rightClick,
    /** Click a widget with shift held. */
    shiftClick,
    /** Click a widget twice inside the double-click threshold. */
    doubleClick,
    /** Click at raw coordinates. */
    clickAt,
    /** Scroll over a widget. */
    scroll,
    /** Drag from one widget to another. */
    drag,
    /** Drag from a widget to raw coordinates. */
    dragTo,
    /** Focus a widget. */
    focus,
    /** Drop focus. */
    blur,
    /** Press and release a key with modifiers held. */
    key,
    /** Press a key and leave it down. */
    keyDown,
    /** Release a key. */
    keyUp,
    /** Type a string one character per step. */
    type,
    /** Replace a widget's text. */
    typeInto,
    /** Turn the player through the real mouse-look path. */
    embodyTurn,
    /** Press, hold or release a key or a bind through the real keyboard handler. */
    embodyKey,
    /** Type a character through the real keyboard handler. */
    embodyType,
    /** Click a mouse button through the real handler. */
    embodyClick,
    /** Release every hold the embodied player input carries. */
    embodyRelease,
    // endregion

    // region waiting
    /** Wait a number of rendered frames. */
    waitFrames,
    /** Wait a number of client ticks. */
    waitTicks,
    /** Wait a wall-clock time. */
    waitMs,
    /** Wait for a client-side condition. */
    waitUntil,
    /** Wait for a condition evaluated on the integrated server thread. */
    waitUntilServer,
    /** Wait for a widget's reported text to contain a substring. */
    waitForText,
    // endregion

    // region assertions
    /** A named boolean assertion. */
    check,
    /** An equality assertion. */
    checkEquals,
    /** A widget exists. */
    checkExists,
    /** A widget does not exist. */
    checkNotExists,
    /** A selector matches a number of widgets. */
    checkCount,
    /** A widget is visible. */
    checkVisible,
    /** A widget holds focus. */
    checkFocused,
    /** A widget is hovered. */
    checkHovered,
    /** A widget is an instance of a type. */
    checkClass,
    /** A widget's bounds match. */
    checkBounds,
    /** The shown screen is an instance of a type. */
    checkScreen,
    /** The widget tree matches its recorded baseline. */
    checkTree,
    /** A captured image matches its golden baseline. */
    checkGoldenImage,
    /** A capture with the given label has been written to disk. */
    checkCapture,
    // endregion

    // region structure and tooling
    /** A label for the steps that follow. */
    group,
    /** A step that only names a repeated block. */
    repeat,
    /** Write a line into the step log. */
    log,
    /** Runs an action on the client without recording an assertion. */
    action,
    /** Capture the full frame. */
    screenshot,
    /** Capture one widget. */
    screenshotElement,
    /** Capture an arbitrary colour surface. */
    screenshotSurface,
    /** Capture a labelled run of consecutive frames. */
    screenshotSequence,
    /** Append a record to the scenario's timeline log. */
    timelineRecord,
    /** Cleanup that runs on the client after the scenario's steps. */
    teardown,
    /** Cleanup that runs on the integrated server after the scenario's steps. */
    teardownServer,
    // endregion

    // region multi-process
    /** Tells the other processes one segment finished, on the process that owns it. */
    announce,
    /** Waits for the processes that report a segment to finish it. */
    barrier,
    /** Asks the dedicated server for a value and compares it with the client's own. */
    sync,
    /** Asks the dedicated server for a value and stores it in the client's scratch state. */
    fetch
    // endregion
}
