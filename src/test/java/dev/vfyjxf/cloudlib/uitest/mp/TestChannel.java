package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * A plain socket standing in for one child process.
 *
 * <p>The hub's semantics are about what arrives on the wire, so the tests use the wire rather than
 * the game-side client: a {@code TestChannel} says hello (and consumes the config the hub answers
 * with), then sends and receives raw messages with a deadline on every read.
 */
final class TestChannel implements AutoCloseable {

    private final Socket socket;

    private final BufferedReader in;

    private final PrintWriter out;

    private final Msg config;

    TestChannel(int port, String role) throws IOException {
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(5_000);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        send(Msg.hello(role, 4242L));
        @Nullable
        Msg answer = receive(Duration.ofSeconds(5));
        if (answer == null || !MpMessages.config.equals(answer.type())) {
            throw new IllegalStateException("the hub did not answer the hello with a config: " + answer);
        }
        config = answer;
    }

    /** The config the hub answered the hello with. */
    Msg config() {
        return config;
    }

    void send(Msg msg) {
        sendRaw(MpMessages.json(msg));
    }

    /** Writes a line straight onto the wire, for the malformed-line cases. */
    void sendRaw(String line) {
        out.println(line);
        out.flush();
    }

    /**
     * The next message, or {@code null} when none arrives inside the budget — including when the
     * other end has hung up, which for these tests reads the same way: nothing is coming.
     */
    @Nullable
    Msg receive(Duration budget) throws IOException {
        socket.setSoTimeout((int) Math.max(1L, budget.toMillis()));
        String line;
        try {
            line = in.readLine();
        } catch (SocketTimeoutException e) {
            return null;
        } catch (IOException e) {
            return null;
        }
        return line == null ? null : MpMessages.parse(line);
    }

    /** The next message of the given type, draining everything else, or {@code null} on timeout. */
    @Nullable
    Msg receiveOfType(String type, Duration budget) throws IOException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                return null;
            }
            Msg msg = receive(Duration.ofNanos(remaining));
            if (msg == null) {
                return null;
            }
            if (type.equals(msg.type())) {
                return msg;
            }
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
