package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One process's view of the control channel, and the only thing a step ever touches.
 *
 * <p>Nothing here ever blocks a game thread. The connection is established on a background thread
 * with a connect budget, every send is queued for a writer thread, and everything the hub
 * broadcasts is applied to a mirror the game thread reads without any synchronization beyond the
 * map's own. That mirror <em>is</em> the barrier mechanism: a step waiting for another process
 * polls {@link #segmentStatus} frame by frame instead of parking on a socket.
 *
 * <p>What the mirror keeps:
 * <ul>
 *   <li>{@link #config()} — selection, client roles and the game port, so the run's content has
 *       exactly one source of truth;</li>
 *   <li>{@link #isBegun()} — the hub released the run;</li>
 *   <li>the segment statuses, keyed {@code scenario#segment#role};</li>
 *   <li>probe answers, but only the ones this role asked for — a probe id starts with the asking
 *       role, so a process discards the other processes' answers instead of accumulating them;</li>
 *   <li>probe requests, but only in the server — a client that queued them would keep every other
 *       client's request forever;</li>
 *   <li>the roles that died ({@link #isRoleDead}) and the roles that finished
 *       ({@link #isRoleFinished});</li>
 *   <li>{@link #isLost()} — the connection dropped, the hub said shutdown, or it never came up.</li>
 * </ul>
 *
 * <p>{@link #sendSegmentDone} updates the mirror itself, because the hub relays to everybody
 * <em>but</em> the sender: without the local update a process's own segment would read as pending
 * to its own barriers.
 */
public final class MpHubClient implements AutoCloseable {

    /**
     * The run's content, as the hub broadcast it.
     *
     * @param selection   the selection every process expands
     * @param clientRoles the client roles the run has, in the orchestrator's order
     * @param gamePort    the dedicated server's port, for the client that has to join it
     */
    public record Config(String selection, List<String> clientRoles, int gamePort) {

        public Config {
            clientRoles = List.copyOf(clientRoles);
        }
    }

    private static final long pollMillis = 200L;

    private final String host;

    private final int port;

    private final String selfRole;

    private final long connectBudgetMs;

    private final BlockingQueue<String> outbound = new LinkedBlockingQueue<>();

    private final CountDownLatch connectFinished = new CountDownLatch(1);

    private final AtomicBoolean closed = new AtomicBoolean();

    private final AtomicInteger probeCounter = new AtomicInteger();

    private final Map<String, String> segmentStatus = new ConcurrentHashMap<>();

    private final Map<String, Msg> probeResponses = new ConcurrentHashMap<>();

    private final Queue<Msg> probeRequests = new ConcurrentLinkedQueue<>();

    private final Set<String> deadRoles = ConcurrentHashMap.newKeySet();

    private final Set<String> runDoneRoles = ConcurrentHashMap.newKeySet();

    private volatile @Nullable Config config;

    private volatile boolean begun;

    private volatile boolean lost;

    private volatile @Nullable PrintWriter writer;

    private MpHubClient(String host, int port, String selfRole, Duration connectBudget) {
        this.host = host;
        this.port = port;
        this.selfRole = selfRole;
        this.connectBudgetMs = Math.max(1L, connectBudget.toMillis());
    }

    /**
     * Connects on a background thread and returns at once, so a game thread calling this pays for
     * nothing. A connection that never comes up shows as {@link #isLost()}.
     */
    public static MpHubClient spawn(String host, int port, String selfRole, Duration connectBudget) {
        MpHubClient client = new MpHubClient(host, port, selfRole, connectBudget);
        client.start();
        return client;
    }

    private void start() {
        Thread reader = new Thread(this::readLoop, "cloudlib-mptest-hub-reader-" + selfRole);
        reader.setDaemon(true);
        reader.start();
        Thread writer = new Thread(this::writeLoop, "cloudlib-mptest-hub-writer-" + selfRole);
        writer.setDaemon(true);
        writer.start();
    }

    /** The role this process answers to. */
    public String selfRole() {
        return selfRole;
    }

    /** The hub's configuration, once it arrived. */
    public @Nullable Config config() {
        return config;
    }

    /** Whether the hub's configuration has arrived. */
    public boolean hasConfig() {
        return config != null;
    }

    /**
     * Waits for the hub's configuration.
     *
     * <p>Blocking on purpose: it exists for a startup path that runs off the game thread. A run
     * that keeps its frame clock instead polls {@link #config()} and checks its own deadline.
     */
    public boolean awaitConfig(Duration budget) {
        long deadline = System.nanoTime() + budget.toNanos();
        while (config == null && !lost) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return config != null;
    }

    /** Whether the hub released the run. */
    public boolean isBegun() {
        return begun;
    }

    /** Whether the control channel is gone. */
    public boolean isLost() {
        return lost;
    }

    /** Marks the channel lost, for a connect that never came up. */
    public void markLost() {
        lost = true;
    }

    /** One segment's outcome, or {@code null} while it is still pending. */
    public @Nullable String segmentStatus(String scenario, int index, String role) {
        return segmentStatus.get(MpMessages.statusKey(scenario, index, role));
    }

    /** Whether one segment finished cleanly. */
    public boolean isSegmentDone(String scenario, int index, String role) {
        return MpMessages.done.equals(segmentStatus(scenario, index, role));
    }

    /** A probe answer, or {@code null} while it has not arrived. */
    public @Nullable Msg probeResponse(String probeId) {
        return probeResponses.get(probeId);
    }

    /** Takes a probe answer, so a retry starts from a clean slate. */
    public @Nullable Msg removeProbeResponse(String probeId) {
        return probeResponses.remove(probeId);
    }

    /** The next probe request, or {@code null} when there is none: only the server ever sees one. */
    public @Nullable Msg pollProbeRequest() {
        return probeRequests.poll();
    }

    /** Whether a role's connection dropped. */
    public boolean isRoleDead(String role) {
        return deadRoles.contains(role);
    }

    /** Whether a role is done: it reported its run finished, or its connection dropped. */
    public boolean isRoleFinished(String role) {
        return runDoneRoles.contains(role) || deadRoles.contains(role);
    }

    /** Child to hub: the dedicated server is listening. */
    public void sendServerReady(int gamePort) {
        send(Msg.serverReady(gamePort));
    }

    /** Child to hub: this client is in the world. */
    public void sendJoined() {
        send(Msg.joined(selfRole));
    }

    /**
     * Child to hub: this process finished one segment.
     *
     * <p>The mirror is updated here rather than in the reader loop, because the hub does not echo
     * to the sender.
     */
    public void sendSegmentDone(String scenario, int index, String role, String status) {
        segmentStatus.put(MpMessages.statusKey(scenario, index, role), status);
        send(Msg.segmentDone(scenario, index, role, status));
    }

    /** Child to hub: this process finished one scenario. */
    public void sendScenarioDone(String scenario, int index, String role) {
        send(Msg.scenarioDone(scenario, index, role));
    }

    /** Child to hub: this process finished the whole selection. */
    public void sendRunDone() {
        send(Msg.runDone(selfRole));
    }

    /**
     * Child to hub: asks {@code responderRole} to answer a probe, and returns the probe's id.
     *
     * <p>The id is prefixed with <em>this</em> role, not with the responder's: the prefix is what
     * lets each process keep its own answers and drop everybody else's, so two clients probing the
     * same server concurrently never read each other's values.
     */
    public String sendProbeRequest(String responderRole, String scenario, int index) {
        String probeId = selfRole + '#' + probeCounter.incrementAndGet();
        send(Msg.probeRequest(probeId, responderRole, scenario, index));
        return probeId;
    }

    /** Child to hub: the answer to a probe, either a value or the reason it failed. */
    public void sendProbeResponse(String probeId, @Nullable String valueJson, @Nullable String error) {
        send(Msg.probeResponse(probeId, valueJson, error));
    }

    /**
     * Releases the channel. The reader thread is the one that owns the socket, so closing the
     * writer is enough to end it — and the run is over by the time anyone calls this.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        PrintWriter target = writer;
        if (target != null) {
            target.close();
        }
    }

    private void send(Msg msg) {
        if (closed.get()) {
            return;
        }
        outbound.offer(MpMessages.json(msg));
    }

    private void readLoop() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), (int) Math.min(connectBudgetMs, Integer.MAX_VALUE));
            socket.setTcpNoDelay(true);
            PrintWriter target = new PrintWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)
            );
            writer = target;
            target.println(MpMessages.json(Msg.hello(selfRole, ProcessHandle.current().pid())));
            target.flush();
            connectFinished.countDown();
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
            );
            String line;
            while ((line = reader.readLine()) != null) {
                apply(line);
            }
        } catch (IOException e) {
            // The hub is gone, or was never there. Either way the run cannot continue, and that is
            // exactly what markLost says below.
        } finally {
            connectFinished.countDown();
            markLost();
        }
    }

    private void apply(String line) {
        Msg msg;
        try {
            msg = MpMessages.parse(line);
        } catch (RuntimeException e) {
            return;
        }
        switch (msg.type()) {
            case MpMessages.config -> {
                String selection = msg.selection();
                config = new Config(selection == null ? "" : selection, msg.clientRoles(), msg.port());
            }
            case MpMessages.begin -> begun = true;
            case MpMessages.fatal -> {
                String role = msg.role();
                if (role != null) {
                    deadRoles.add(role);
                }
            }
            case MpMessages.shutdown -> markLost();
            case MpMessages.segmentDone -> {
                String scenario = msg.scenario();
                String status = msg.status();
                String role = msg.role();
                if (scenario != null && status != null && role != null) {
                    segmentStatus.put(MpMessages.statusKey(scenario, msg.index(), role), status);
                }
            }
            case MpMessages.runDone -> {
                String role = msg.role();
                if (role != null) {
                    runDoneRoles.add(role);
                }
            }
            case MpMessages.probeResponse -> keepProbeResponse(msg);
            case MpMessages.probeRequest -> {
                if (MpMessages.serverRole.equals(selfRole)) {
                    probeRequests.add(msg);
                }
            }
            default -> {
                // 'hello', 'serverReady' and 'joined' carry nothing this process needs to mirror
            }
        }
    }

    private void keepProbeResponse(Msg msg) {
        String probeId = msg.probeId();
        if (probeId == null || !probeId.startsWith(selfRole + '#')) {
            return;
        }
        probeResponses.put(probeId, msg);
    }

    private void writeLoop() {
        while (!closed.get()) {
            String line;
            try {
                line = outbound.poll(pollMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (line == null) {
                continue;
            }
            try {
                connectFinished.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            PrintWriter target = writer;
            if (target == null) {
                continue;
            }
            target.println(line);
            target.flush();
            if (target.checkError()) {
                markLost();
            }
        }
    }
}
