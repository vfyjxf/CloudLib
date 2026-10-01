package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.JsonSyntaxException;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The relay every process talks to: deliberately the dumbest thing in the harness.
 *
 * <p>It accepts one connection per child, answers the {@code hello} with the run's
 * {@link MpMessages#config}, and then relays every other message verbatim to all the <em>other</em>
 * children. It derives exactly one message of its own: {@link MpMessages#begin}, once the dedicated
 * server has reported ready and every client role has joined. Nothing else about segments is known
 * here, which is the point — all segment semantics live in the processes that defined the scenario,
 * so a new segment kind never touches this class.
 *
 * <p>A dropped connection is removed and announced as {@link MpMessages#fatal}, which is how the
 * other processes learn that a role died instead of waiting out a timeout.
 *
 * <p>The hub runs on its own threads (one acceptor, one reader per connection) and neither touches
 * Minecraft, so the orchestrator can host it in a bare JVM.
 */
public final class Hub implements AutoCloseable {

    /** One child's side of the channel. */
    private record Connection(Socket socket, PrintWriter out) {}

    private final ServerSocket listener;

    private final String selection;

    private final List<String> clientRoles;

    private final int gamePort;

    private final Consumer<String> log;

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    private final Set<String> joined = ConcurrentHashMap.newKeySet();

    private final CountDownLatch serverReady = new CountDownLatch(1);

    private final AtomicBoolean begun = new AtomicBoolean();

    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Binds an ephemeral port and starts accepting.
     *
     * @param selection   what every process will be told to expand
     * @param clientRoles the client roles the run has, in the orchestrator's order
     * @param gamePort    the dedicated server's port
     * @param log         where the hub's one-line narration goes
     */
    public Hub(String selection, List<String> clientRoles, int gamePort, Consumer<String> log) throws IOException {
        this.selection = selection;
        this.clientRoles = List.copyOf(clientRoles);
        this.gamePort = gamePort;
        this.log = log;
        this.listener = new ServerSocket(0);
        Thread acceptor = new Thread(this::acceptLoop, "cloudlib-mptest-hub");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    /** The port the children connect to. */
    public int port() {
        return listener.getLocalPort();
    }

    /** The game port the children are told about. */
    public int gamePort() {
        return gamePort;
    }

    /** Whether {@link MpMessages#begin} has been broadcast. */
    public boolean isBegun() {
        return begun.get();
    }

    /** Waits for the dedicated server's {@code serverReady}. */
    public boolean awaitServerReady(Duration budget) throws InterruptedException {
        return serverReady.await(budget.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Waits for the run to be released, for a test that has no frame clock to poll with. */
    public boolean awaitBegun(Duration budget) throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (!begun.get()) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            Thread.sleep(20L);
        }
        return true;
    }

    /**
     * Closes the listener and every connection. The children see a dropped channel and stop through
     * their own finish path, which is how a timed-out run avoids leaking game processes.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            listener.close();
        } catch (IOException e) {
            // The listener is being closed; a failure here changes nothing.
        }
        for (Connection connection : connections.values()) {
            try {
                connection.socket().close();
            } catch (IOException e) {
                // The connection is being closed; a failure here changes nothing.
            }
        }
        connections.clear();
        log.accept("hub closed");
    }

    private void acceptLoop() {
        while (!closed.get()) {
            try {
                Socket socket = listener.accept();
                Thread reader = new Thread(() -> serve(socket), "cloudlib-mptest-hub-conn");
                reader.setDaemon(true);
                reader.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        String role = null;
        try (Socket open = socket;
                BufferedReader in = new BufferedReader(
                    new InputStreamReader(open.getInputStream(), StandardCharsets.UTF_8)
                );
                PrintWriter out = new PrintWriter(
                    new OutputStreamWriter(open.getOutputStream(), StandardCharsets.UTF_8)
                )) {
            String line;
            while ((line = in.readLine()) != null) {
                MpMessages.Msg msg;
                try {
                    msg = MpMessages.parse(line);
                } catch (JsonSyntaxException e) {
                    log.accept("ignoring a malformed control message");
                    continue;
                }
                if (role == null) {
                    role = register(msg, socket, out);
                    continue;
                }
                handle(role, msg);
            }
        } catch (IOException e) {
            // A dropped connection is how a role dies; disconnect() below announces it.
        } finally {
            disconnect(role);
        }
    }

    private @Nullable String register(MpMessages.Msg msg, Socket socket, PrintWriter out) {
        if (!MpMessages.hello.equals(msg.type())) {
            log.accept("a connection spoke before its hello: " + msg.type());
            return null;
        }
        String role = msg.role();
        if (role == null || role.isBlank()) {
            log.accept("a hello without a role");
            return null;
        }
        connections.put(role, new Connection(socket, out));
        log.accept("connected: " + role + " (pid " + msg.pid() + ")");
        out.println(MpMessages.json(MpMessages.Msg.config(selection, clientRoles, gamePort)));
        out.flush();
        return role;
    }

    private void handle(String role, MpMessages.Msg msg) {
        switch (msg.type()) {
            case MpMessages.serverReady -> {
                log.accept("the dedicated server is ready on port " + msg.port());
                serverReady.countDown();
            }
            case MpMessages.joined -> {
                joined.add(role);
                log.accept(role + " is in the world");
            }
            case MpMessages.segmentDone -> log.accept(
                "segment done: " + msg.scenario() + '#' + msg.index() + " '" + msg.role() + "' -> " + msg.status()
            );
            case MpMessages.scenarioDone -> log.accept("scenario done: " + msg.scenario() + " in " + role);
            case MpMessages.runDone -> log.accept(role + " finished the whole selection");
            default -> {
                // probe requests and answers, and anything a future version adds: relay only
            }
        }
        relay(role, msg);
        maybeBegin();
    }

    /** Forwards one message to every child but the one that sent it. */
    private void relay(String from, MpMessages.Msg msg) {
        String line = MpMessages.json(msg);
        for (Map.Entry<String, Connection> entry : connections.entrySet()) {
            if (entry.getKey().equals(from)) {
                continue;
            }
            write(entry.getValue(), line);
        }
    }

    private void broadcast(MpMessages.Msg msg) {
        String line = MpMessages.json(msg);
        for (Connection connection : connections.values()) {
            write(connection, line);
        }
    }

    private void write(Connection connection, String line) {
        connection.out().println(line);
        connection.out().flush();
        // A write failure is not reported by PrintWriter; the reader thread of that connection
        // notices the dropped socket and turns it into a fatal broadcast.
    }

    private synchronized void maybeBegin() {
        if (begun.get() || serverReady.getCount() != 0 || !joined.containsAll(clientRoles)) {
            return;
        }
        begun.set(true);
        log.accept("begin: the server is ready and every client is in the world");
        broadcast(MpMessages.Msg.begin());
    }

    private void disconnect(@Nullable String role) {
        if (role == null) {
            return;
        }
        connections.remove(role);
        if (closed.get()) {
            return;
        }
        log.accept("disconnected: " + role);
        broadcast(MpMessages.Msg.fatal(role));
    }
}
