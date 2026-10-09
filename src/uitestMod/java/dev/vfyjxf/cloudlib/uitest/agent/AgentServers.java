package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The single owner of the running agent transport.
 *
 * <p>Both entry points go through here — the {@code /cloudlib agent server} command and the
 * {@code -Dcloudlib.agent.server} auto-start — so there is exactly one transport and one port at a
 * time. {@link #start(int)} binds it, publishes the port on {@link AgentServerState}, announces the
 * URL on stdout and writes the port-discovery file a script reads; {@link #stop()} reverses every
 * one of those. Start and stop both run on the client thread, which is the thread the
 * {@link AgentTransport} contract expects.
 *
 * <p>The discovery file is written to a temporary sibling and moved into place, so a reader polling
 * the file never sees half a document. The process id in it is what lets a script find the client
 * again after the fact.
 */
public final class AgentServers {

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private static final Object lock = new Object();

    private static final AgentTransport transport = new AgentHttpServer();

    private AgentServers() {}

    /**
     * Starts the transport, or restarts it on a new port when one is already running.
     *
     * @param port the port to bind, or {@code 0} to let the OS pick one
     * @throws IllegalStateException when the port cannot be bound
     */
    public static void start(int port) {
        synchronized (lock) {
            if (transport.isRunning()) {
                transport.stop();
                AgentServerState.stopped();
            }
            try {
                transport.start(port);
            } catch (RuntimeException e) {
                deleteServerInfo();
                throw e;
            }
            int boundPort = transport.port();
            AgentServerState.running(boundPort);
            writeServerInfo(boundPort);
            System.out.println("cloudlib-agent http://127.0.0.1:" + boundPort);
        }
    }

    /** Stops the transport and clears the published identity and the discovery file. */
    public static void stop() {
        synchronized (lock) {
            if (!transport.isRunning()) {
                return;
            }
            transport.stop();
            AgentServerState.stopped();
            deleteServerInfo();
            System.out.println("cloudlib-agent stopped");
        }
    }

    /** Whether the transport is accepting requests. */
    public static boolean isRunning() {
        synchronized (lock) {
            return transport.isRunning();
        }
    }

    /** The bound port, or {@code 0} while stopped. */
    public static int port() {
        synchronized (lock) {
            return transport.port();
        }
    }

    /** A snapshot of the server's identity for the {@code status} command and for scripts. */
    public static Status status() {
        synchronized (lock) {
            return new Status(transport.isRunning(), transport.port(), ProcessHandle.current().pid());
        }
    }

    private static void writeServerInfo(int port) {
        JsonObject info = new JsonObject();
        info.addProperty("port", port);
        info.addProperty("pid", ProcessHandle.current().pid());
        Path target = AgentPaths.serverInfoFile();
        try {
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, gson.toJson(info), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("could not write the agent port-discovery file: " + target, e);
        }
    }

    private static void deleteServerInfo() {
        try {
            Files.deleteIfExists(AgentPaths.serverInfoFile());
        } catch (IOException e) {
            // The server is already stopped; a stale discovery file is a nuisance, not a failure.
        }
    }

    /**
     * The transport's identity: whether it is listening, on which port, and which process owns it.
     *
     * @param running whether the transport is accepting requests
     * @param port the bound port, or {@code 0} while stopped
     * @param pid the client process's id
     */
    public record Status(boolean running, int port, long pid) {

        /** A one-line rendering for the in-game {@code status} command. */
        public String describe() {
            return running
                    ? "agent server: running on http://127.0.0.1:" + port + " (pid " + pid + ")"
                    : "agent server: stopped";
        }
    }
}
