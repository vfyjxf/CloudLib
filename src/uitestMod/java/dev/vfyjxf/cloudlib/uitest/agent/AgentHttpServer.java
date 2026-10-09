package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The HTTP transport of the agent tool surface: a JDK {@link HttpServer} bound to loopback.
 *
 * <p>Every route is a thin adapter over {@link AgentServices#tools()}. The handler thread parses the
 * request, hops onto the Minecraft client thread to run the service call, and renders the answer
 * into the shared envelope {@code {schema, ok, tick, data|error}}. A request that names no route
 * answers 404, one that omits a required parameter answers 400 with {@code BAD_REQUEST}, and any
 * other failure of the request itself answers 500 with {@code INTERNAL}; a service that reports a
 * domain failure (a stale scene, a route that resolves nowhere) still answers 200 with
 * {@code ok:false} and the service's own code.
 *
 * <p><b>The thread red line.</b> The handler thread never reads Minecraft, {@code Scene} or
 * {@code Widget} state. It reads {@link Minecraft#getInstance()} once to schedule the call, and the
 * call itself runs on the client thread. A client thread that does not answer within ten seconds
 * yields {@link AgentErrors#timeout}, and a client that is not up yet yields
 * {@link AgentErrors#notRunning} — the server stays usable across the client's whole life.
 *
 * <p><b>Query decoding.</b> Parameters are read from the raw query string and decoded by
 * {@link #percentDecode(String)}, which resolves {@code %XX} escapes and nothing else. In
 * particular it never turns {@code +} into a space: a widget key is allowed to contain {@code +}
 * and a route is allowed to contain it too, so treating it as an encoded space would silently
 * rewrite the selector the caller sent.
 */
public final class AgentHttpServer implements AgentTransport {

    private static final Gson gson = new Gson();

    /** How long a handler thread waits for the client thread before giving up. */
    private static final long hopTimeoutMs = 10_000L;

    /** The largest request body read, so a stray client cannot exhaust the heap. */
    private static final int maxBodyBytes = 1 << 20;

    /** The pad {@code /ui/screenshot} uses around an element crop when the caller omits it. */
    private static final int defaultPad = 8;

    private final Object lock = new Object();

    private @Nullable HttpServer server;

    private @Nullable ExecutorService executor;

    @Override
    public void start(int port) {
        synchronized (lock) {
            if (server != null) {
                throw new IllegalStateException("the agent http server is already running");
            }
            try {
                HttpServer bound = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
                ExecutorService pool = Executors.newFixedThreadPool(4, runnable -> {
                    Thread thread = new Thread(runnable, "cloudlib-agent-http");
                    thread.setDaemon(true);
                    return thread;
                });
                bound.setExecutor(pool);
                bound.createContext("/", this::handle);
                bound.start();
                server = bound;
                executor = pool;
            } catch (IOException e) {
                throw new IllegalStateException("could not bind the agent http server to 127.0.0.1:" + port, e);
            }
        }
    }

    @Override
    public void stop() {
        HttpServer bound;
        ExecutorService pool;
        synchronized (lock) {
            if (server == null) {
                return;
            }
            bound = server;
            pool = executor;
            server = null;
            executor = null;
        }
        bound.stop(0);
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        synchronized (lock) {
            return server != null;
        }
    }

    @Override
    public int port() {
        synchronized (lock) {
            HttpServer bound = server;
            return bound == null ? 0 : bound.getAddress().getPort();
        }
    }

    private void handle(HttpExchange exchange) {
        try {
            Answer answer = dispatch(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getRawPath(),
                parseQuery(exchange.getRequestURI().getRawQuery()),
                readBody(exchange)
            );
            respond(exchange, answer.status(), answer.tick(), answer.result());
        } catch (BadRequest e) {
            respondQuietly(exchange, 400, AgentResult.error(AgentErrors.badRequest, messageOf(e)));
        } catch (Throwable t) {
            respondQuietly(exchange, 500, AgentResult.error(AgentErrors.internal, describe(t)));
        } finally {
            exchange.close();
        }
    }

    private Answer dispatch(String method, String path, Map<String, String> query, String body) {
        AgentToolService tools = AgentServices.tools();
        switch (method) {
            case "GET" -> {
                switch (path) {
                    case "/health" -> {
                        return hop(tools::health);
                    }
                    case "/scenes" -> {
                        return hop(tools::scenes);
                    }
                    case "/ui/tree" -> {
                        int scene = requireInt(query, "scene");
                        Integer maxDepth = optionalInt(query, "maxDepth");
                        String routePrefix = query.get("routePrefix");
                        boolean slim = optionalBool(query, "slim", false);
                        return hop(() -> tools.uiTree(scene, maxDepth, routePrefix, slim));
                    }
                    case "/ui/inspect" -> {
                        int scene = requireInt(query, "scene");
                        String route = requireString(query, "route");
                        return hop(() -> tools.uiInspect(scene, route));
                    }
                    case "/ui/screenshot" -> {
                        Integer scene = optionalInt(query, "scene");
                        String route = query.get("route");
                        Integer requestedPad = optionalInt(query, "pad");
                        int pad = requestedPad != null ? requestedPad : defaultPad;
                        String format = query.get("format");
                        return hop(() -> tools.uiScreenshot(scene, route, pad, format));
                    }
                    case "/ui/export" -> {
                        int scene = requireInt(query, "scene");
                        boolean all = optionalBool(query, "all", false);
                        Integer maxMarks = optionalInt(query, "maxMarks");
                        String format = query.get("format");
                        return hop(() -> tools.uiExport(scene, all, maxMarks, format));
                    }
                    case "/picker/status" -> {
                        return hop(tools::pickerStatus);
                    }
                    case "/uitest/report" -> {
                        return hop(tools::uitestReport);
                    }
                    default -> {
                        // fall through to the 404 below
                    }
                }
            }
            case "POST" -> {
                switch (path) {
                    case "/picker/start" -> {
                        return hop(tools::pickerStart);
                    }
                    case "/picker/cancel" -> {
                        return hop(tools::pickerCancel);
                    }
                    case "/uitest/run" -> {
                        String selection = requireSelection(body);
                        return hop(() -> tools.uitestRun(selection));
                    }
                    default -> {
                        // fall through to the 404 below
                    }
                }
            }
            default -> {
                // fall through to the 404 below
            }
        }
        return new Answer(
            404,
            -1,
            AgentResult.error(AgentErrors.badRequest, "no such endpoint: " + method + " " + path)
        );
    }

    /**
     * Runs {@code call} on the client thread and waits for it, enforcing the ten-second deadline.
     * The tick is read here, on the client thread, because it is client state: it is the level's
     * game time when a world is loaded and {@code -1} otherwise (including while the client is not
     * up at all).
     */
    private Answer hop(ServiceCall call) {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return new Answer(
                200,
                -1,
                AgentResult.error(AgentErrors.notRunning, "the Minecraft client is not running")
            );
        }
        CompletableFuture<Answer> future = new CompletableFuture<>();
        client.execute(() -> {
            try {
                long tick = client.level != null ? client.level.getGameTime() : -1L;
                future.complete(new Answer(200, tick, call.call()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get(hopTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return new Answer(
                200,
                -1,
                AgentResult
                        .error(AgentErrors.timeout, "the client thread did not answer within " + hopTimeoutMs + " ms")
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Answer(
                200,
                -1,
                AgentResult.error(AgentErrors.internal, "interrupted while waiting for the client thread")
            );
        } catch (ExecutionException e) {
            return new Answer(200, -1, AgentResult.error(AgentErrors.internal, describe(e.getCause())));
        }
    }

    private static void respond(HttpExchange exchange, int status, long tick, AgentResult result) throws IOException {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("schema", 1);
        envelope.addProperty("ok", result.ok());
        envelope.addProperty("tick", tick);
        if (result.ok()) {
            JsonObject data = result.data();
            envelope.add("data", data != null ? data : new JsonObject());
        } else {
            JsonObject error = new JsonObject();
            error.addProperty("code", result.errorCode());
            error.addProperty("message", result.errorMessage());
            envelope.add("error", error);
        }
        byte[] bytes = gson.toJson(envelope).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Answers after the response may already have been committed; a failure here has no recourse. */
    private static void respondQuietly(HttpExchange exchange, int status, AgentResult result) {
        try {
            respond(exchange, status, -1, result);
        } catch (IOException ignored) {
            // The client hung up or the response was already sent; nothing left to do.
        }
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBodyBytes) {
                    throw new BadRequest("request body is larger than " + maxBodyBytes + " bytes");
                }
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    /**
     * Reads {@code selection} from a POST body. An empty body and {@code {}} are both tolerated as
     * an object without the field, which then fails as a missing required parameter — what a caller
     * gets back is the ordinary 400 envelope rather than a parse error, so an adapter that always
     * sends {@code {}} still gets a well-formed answer.
     */
    private static String requireSelection(String body) {
        String text = body == null || body.isBlank() ? "{}" : body;
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(text);
        } catch (JsonParseException e) {
            throw new BadRequest("request body is not valid JSON");
        }
        if (!parsed.isJsonObject()) {
            throw new BadRequest("request body must be a JSON object");
        }
        JsonElement selection = parsed.getAsJsonObject().get("selection");
        if (selection == null || !selection.isJsonPrimitive() || !selection.getAsJsonPrimitive().isString()) {
            throw new BadRequest("missing required field: selection");
        }
        return selection.getAsString();
    }

    private static Map<String, String> parseQuery(@Nullable String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            params.put(percentDecode(key), percentDecode(value));
        }
        return params;
    }

    /**
     * Resolves {@code %XX} escapes and leaves every other character — {@code +} above all — exactly
     * as it was sent. Characters are gathered as UTF-8 bytes and decoded once, so a multi-byte
     * escape sequence and a literal non-ASCII character both come back as the caller's text.
     */
    private static String percentDecode(String value) {
        if (value.indexOf('%') < 0) {
            return value;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(value.length());
        int index = 0;
        while (index < value.length()) {
            char current = value.charAt(index);
            if (current == '%' && index + 2 < value.length()) {
                int high = Character.digit(value.charAt(index + 1), 16);
                int low = Character.digit(value.charAt(index + 2), 16);
                if (high >= 0 && low >= 0) {
                    out.write((high << 4) | low);
                    index += 3;
                    continue;
                }
            }
            int codePoint = value.codePointAt(index);
            byte[] encoded = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8);
            out.write(encoded, 0, encoded.length);
            index += Character.charCount(codePoint);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static int requireInt(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null) {
            throw new BadRequest("missing required parameter: " + name);
        }
        return parseInteger(name, value);
    }

    private static @Nullable Integer optionalInt(Map<String, String> query, String name) {
        String value = query.get(name);
        return value == null ? null : parseInteger(name, value);
    }

    private static boolean optionalBool(Map<String, String> query, String name, boolean fallback) {
        String value = query.get(name);
        if (value == null) {
            return fallback;
        }
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        throw new BadRequest("parameter '" + name + "' is not a boolean: " + value);
    }

    private static int parseInteger(String name, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("parameter '" + name + "' is not an integer: " + value);
        }
    }

    private static String requireString(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null) {
            throw new BadRequest("missing required parameter: " + name);
        }
        return value;
    }

    private static String describe(@Nullable Throwable throwable) {
        return throwable == null ? "unknown failure" : throwable.toString();
    }

    private static String messageOf(@Nullable Throwable throwable) {
        if (throwable == null) {
            return "unknown failure";
        }
        String message = throwable.getMessage();
        return message == null ? throwable.toString() : message;
    }

    @Override
    public String toString() {
        return "AgentHttpServer[" + (isRunning() ? "port=" + port() : "stopped") + "]";
    }

    /** One service method as the client thread will run it. */
    @FunctionalInterface
    private interface ServiceCall {
        AgentResult call();
    }

    /** A dispatch outcome: the HTTP status, the client tick it was observed at, and the payload. */
    private record Answer(int status, long tick, AgentResult result) {}

    /** A malformed request the handler renders as a 400 {@code BAD_REQUEST} envelope. */
    private static final class BadRequest extends RuntimeException {

        private static final long serialVersionUID = 1L;

        BadRequest(String message) {
            super(message);
        }
    }
}
