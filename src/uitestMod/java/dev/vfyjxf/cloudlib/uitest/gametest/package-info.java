/**
 * Server-side game tests of the library, run by {@code runGameTestServer} in the dedicated-server
 * process.
 *
 * <p>These are the harness mod's own tests of CloudLib behaviour that only a real integrated server
 * can show: a block entity standing in a real level, the subscription host it hands over, the
 * payloads the engine puts on the wire while the server ticks. The harness mod is loaded by
 * {@code runGameTestServer} — the game-test server's enabled namespaces name {@code cloudlibuitest}
 * as well as {@code cloudlib} — which is what makes this the place for them: a game test needs a mod
 * of its own to hang off, and none of it may reach the shipped jar.
 *
 * <p>{@link dev.vfyjxf.cloudlib.uitest.gametest.TestViewer} is the piece that makes the path
 * observable: a mock player whose connection is an embedded channel, recording the payloads the
 * server sends before the protocol encoder turns them into bytes.
 */
@org.jspecify.annotations.NullMarked
package dev.vfyjxf.cloudlib.uitest.gametest;
