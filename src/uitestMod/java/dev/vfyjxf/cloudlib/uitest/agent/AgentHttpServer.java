package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceLoader;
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
 * answers 404 with {@code NOT_FOUND}, one that omits a required parameter answers 400 with
 * {@code BAD_REQUEST}, and any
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

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    /** Serializes explicit nulls, so a documented member like {@code blockEntity} is never dropped. */
    private static final Gson gson = new GsonBuilder().serializeNulls().create();

    /** How long a handler thread waits for the client thread before giving up. */
    private static final long hopTimeoutMs = 10_000L;

    /** The largest request body read, so a stray client cannot exhaust the heap. */
    private static final int maxBodyBytes = 1 << 20;

    /** The pad {@code /ui/screenshot} uses around an element crop when the caller omits it. */
    private static final int defaultPad = 8;

    /** The page {@code /debug/events} returns when the caller omits {@code limit}. */
    private static final int defaultEventLimit = 200;

    /**
     * The {@code caught} default of {@code POST /debug/exception}: off, because a probe that also
     * reported every caught exception would drown the interesting throw in routine control flow.
     */
    private static final boolean defaultExceptionCaught = false;

    /** The {@code uncaught} default of {@code POST /debug/exception}: a bare probe watches escapes. */
    private static final boolean defaultExceptionUncaught = true;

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

    /**
     * One route: parses the request's parameters on the handler thread, then defers the service
     * call itself. A malformed parameter fails in {@link #prepare} with a {@link BadRequest}, so
     * the caller still gets a 400 rather than the 500 a client-thread failure would render as.
     *
     * <p>Public so a namespace that lives in its own class — {@code agent/net/NetRoutes} and the
     * like — can register its endpoints through {@link #route} or {@link #routeDirect} without this
     * file having to know about it. The parameter readers it will need ({@link #requireJsonObject},
     * {@link #requireIntField}, {@link #optionalInt}, …) are public for the same reason.
     */
    @FunctionalInterface
    public interface Route {
        ServiceCall prepare(Map<String, String> query, String body);
    }

    /** Every endpoint, keyed by {@code "METHOD /path"} and registered in namespace blocks. */
    private static final Map<String, Endpoint> routes = new LinkedHashMap<>();

    static {
        registerUi();
        registerPicker();
        registerUitest();
        registerJvm();
        registerWorld();
        registerDebug();
        // Later namespaces (net, expose, snapshot, …) self-register through the AgentRoutesProvider
        // SPI: each ships a META-INF/services entry and is discovered here, so landing one never
        // edits this file. A provider that throws is skipped, not fatal.
        for (AgentRoutesProvider provider : ServiceLoader
                .load(AgentRoutesProvider.class, AgentHttpServer.class.getClassLoader())) {
            try {
                provider.registerRoutes();
            } catch (RuntimeException e) {
                logger.warn("[agent] route provider {} failed to register", provider.getClass().getName(), e);
            }
        }
    }

    /** Registers a route whose service call runs on the Minecraft client thread. */
    public static void route(String method, String path, Route route) {
        register(method + " " + path, new Endpoint(route, true));
    }

    /**
     * Registers a route whose service call runs on the handler thread.
     *
     * <p>Reserved for the routes that must not be hopped: the debug surface answers HTTP about a
     * debugger whose whole point is that the client thread may be stopped, and a hop would wait for
     * the very thread {@code /debug/resume} exists to release. Reading client state from a handler
     * thread is not the risk here — these services touch only debugger state and cached snapshots —
     * so the one debug route that does read the client, {@code /debug/track}, hops like everything
     * else.
     *
     * <p>Public for the reason {@link Route} gives.
     */
    public static void routeDirect(String method, String path, Route route) {
        register(method + " " + path, new Endpoint(route, false));
    }

    /** Puts one endpoint, refusing to shadow an already-registered key. */
    private static void register(String key, Endpoint endpoint) {
        if (routes.putIfAbsent(key, endpoint) != null) {
            throw new IllegalStateException("duplicate agent route: " + key);
        }
    }

    // region route namespaces

    private static void registerUi() {
        route("GET", "/health", (query, body) -> AgentServices.tools()::health);
        route("GET", "/scenes", (query, body) -> AgentServices.tools()::scenes);
        route("GET", "/ui/tree", (query, body) -> {
            int scene = requireInt(query, "scene");
            Integer maxDepth = optionalInt(query, "maxDepth");
            String routePrefix = query.get("routePrefix");
            boolean slim = optionalBool(query, "slim", false);
            return () -> AgentServices.tools().uiTree(scene, maxDepth, routePrefix, slim);
        });
        route("GET", "/ui/inspect", (query, body) -> {
            int scene = requireInt(query, "scene");
            String widgetRoute = requireString(query, "route");
            return () -> AgentServices.tools().uiInspect(scene, widgetRoute);
        });
        route("GET", "/ui/screenshot", (query, body) -> {
            Integer scene = optionalInt(query, "scene");
            String widgetRoute = query.get("route");
            Integer requestedPad = optionalInt(query, "pad");
            int pad = requestedPad != null ? requestedPad : defaultPad;
            String format = query.get("format");
            return () -> AgentServices.tools().uiScreenshot(scene, widgetRoute, pad, format);
        });
        route("GET", "/ui/export", (query, body) -> {
            int scene = requireInt(query, "scene");
            boolean all = optionalBool(query, "all", false);
            Integer maxMarks = optionalInt(query, "maxMarks");
            String format = query.get("format");
            return () -> AgentServices.tools().uiExport(scene, all, maxMarks, format);
        });
    }

    private static void registerPicker() {
        route("GET", "/picker/status", (query, body) -> AgentServices.tools()::pickerStatus);
        route("POST", "/picker/start", (query, body) -> AgentServices.tools()::pickerStart);
        route("POST", "/picker/cancel", (query, body) -> AgentServices.tools()::pickerCancel);
    }

    private static void registerUitest() {
        route("GET", "/uitest/report", (query, body) -> AgentServices.tools()::uitestReport);
        route("POST", "/uitest/run", (query, body) -> {
            String selection = requireSelection(body);
            return () -> AgentServices.tools().uitestRun(selection);
        });
    }

    private static void registerJvm() {
        route("GET", "/jvm/threads", (query, body) -> {
            boolean stacks = optionalBool(query, "stacks", false);
            return () -> AgentServices.tools().jvmThreads(stacks);
        });
        route("GET", "/jvm/memory", (query, body) -> AgentServices.tools()::jvmMemory);
        route("GET", "/jvm/perf", (query, body) -> AgentServices.tools()::jvmPerf);
    }

    private static void registerWorld() {
        route("GET", "/world/block", (query, body) -> {
            int x = requireInt(query, "x");
            int y = requireInt(query, "y");
            int z = requireInt(query, "z");
            return () -> AgentServices.tools().worldBlock(x, y, z);
        });
        route("GET", "/world/entities", (query, body) -> {
            Double radius = optionalDouble(query, "radius");
            return () -> AgentServices.tools().worldEntities(radius);
        });
        route("GET", "/world/entity", (query, body) -> {
            int id = requireInt(query, "id");
            return () -> AgentServices.tools().worldEntity(id);
        });
        route("GET", "/world/player", (query, body) -> AgentServices.tools()::worldPlayer);
    }

    /**
     * The debug surface. Everything except {@code /debug/track} runs on the handler thread — see
     * {@link #routeDirect} — because a debugger session's state belongs to no Minecraft thread and
     * because {@code /debug/resume} must stay callable while the client thread is suspended by a
     * held breakpoint. Every route takes an optional {@code scope}/{@code token} pair, read from
     * the query on a GET and from the body on a POST, and every existing route keeps working with
     * neither, which addresses the default scope.
     */
    private static void registerDebug() {
        routeDirect("POST", "/debug/scope", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            String name = optionalStringField(request, "name");
            Integer ttlSeconds = optionalIntField(request, "ttlSeconds");
            return () -> AgentServices.debug().openScope(name, ttlSeconds);
        });
        routeDirect("POST", "/debug/scope/close", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            int scope = requireIntField(request, "scope");
            String token = requireStringField(request, "token");
            return () -> AgentServices.debug().closeScope(scope, token);
        });
        routeDirect("GET", "/debug/scopes", (query, body) -> AgentServices.debug()::scopes);
        routeDirect("POST", "/debug/attach", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            return () -> AgentServices.debug().attach(scope, token);
        });
        routeDirect("POST", "/debug/detach", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            return () -> AgentServices.debug().detach(scope, token);
        });
        routeDirect("GET", "/debug/status", (query, body) -> {
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().status(scope, token);
        });
        routeDirect("POST", "/debug/breakpoint", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String className = requireStringField(request, "className");
            Integer line = optionalIntField(request, "line");
            String method = optionalStringField(request, "method");
            boolean hold = optionalBoolField(request, "hold", false);
            String condition = optionalStringField(request, "condition");
            String log = optionalStringField(request, "log");
            boolean logHit = optionalBoolField(request, "logHit", false);
            return () -> AgentServices.debug()
                    .addBreakpoint(scope, token, className, line, method, hold, condition, log, logHit);
        });
        routeDirect("POST", "/debug/breakpoint/remove", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            int id = requireIntField(request, "id");
            return () -> AgentServices.debug().removeBreakpoint(scope, token, id);
        });
        routeDirect("GET", "/debug/breakpoints", (query, body) -> {
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().breakpoints(scope, token);
        });
        routeDirect("POST", "/debug/exception", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String className = requireStringField(request, "className");
            boolean caught = optionalBoolField(request, "caught", defaultExceptionCaught);
            boolean uncaught = optionalBoolField(request, "uncaught", defaultExceptionUncaught);
            boolean hold = optionalBoolField(request, "hold", false);
            return () -> AgentServices.debug().addException(scope, token, className, caught, uncaught, hold);
        });
        routeDirect("POST", "/debug/exception/remove", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            int id = requireIntField(request, "id");
            return () -> AgentServices.debug().removeException(scope, token, id);
        });
        routeDirect("GET", "/debug/exceptions", (query, body) -> {
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().exceptions(scope, token);
        });
        routeDirect("POST", "/debug/eval", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String expression = requireStringField(request, "expression");
            Long threadId = optionalLongField(request, "threadId");
            Integer requestedFrame = optionalIntField(request, "frame");
            int frame = requestedFrame == null ? 0 : requestedFrame;
            boolean allowInvoke = optionalBoolField(request, "allowInvoke", false);
            boolean compile = optionalBoolField(request, "compile", false);
            return () -> AgentServices.debug()
                    .evaluate(scope, token, expression, threadId, frame, allowInvoke, compile);
        });
        routeDirect("POST", "/debug/watchpoint", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String className = requireStringField(request, "className");
            String field = requireStringField(request, "field");
            boolean access = optionalBoolField(request, "access", false);
            boolean modify = optionalBoolField(request, "modify", false);
            return () -> AgentServices.debug().addWatchpoint(scope, token, className, field, access, modify);
        });
        routeDirect("POST", "/debug/watchpoint/remove", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            int id = requireIntField(request, "id");
            return () -> AgentServices.debug().removeWatchpoint(scope, token, id);
        });
        routeDirect("GET", "/debug/watchpoints", (query, body) -> {
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().watchpoints(scope, token);
        });
        routeDirect("GET", "/debug/events", (query, body) -> {
            long after = optionalLong(query, "after", 0L);
            Integer requested = optionalInt(query, "limit");
            int limit = requested == null ? defaultEventLimit : requested;
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().events(after, limit, scope, token);
        });
        routeDirect("GET", "/debug/frames", (query, body) -> {
            long event = requireLong(query, "event");
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().frames(event, scope, token);
        });
        routeDirect("POST", "/debug/resume", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            return () -> AgentServices.debug().resume(scope, token);
        });
        route("POST", "/debug/track", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String name = requireStringField(request, "name");
            String root = requireStringField(request, "root");
            String path = optionalStringField(request, "path");
            String resolved = path == null ? "" : path;
            boolean fieldOnly = optionalBoolField(request, "fieldOnly", false);
            return () -> AgentServices.debug().addTrack(scope, token, name, root, resolved, fieldOnly);
        });
        routeDirect("POST", "/debug/track/remove", (query, body) -> {
            JsonObject request = requireJsonObject(body);
            Integer scope = optionalIntField(request, "scope");
            String token = optionalStringField(request, "token");
            String name = requireStringField(request, "name");
            return () -> AgentServices.debug().removeTrack(scope, token, name);
        });
        routeDirect("GET", "/debug/tracks", (query, body) -> {
            Integer scope = optionalInt(query, "scope");
            String token = query.get("token");
            return () -> AgentServices.debug().tracks(scope, token);
        });
    }

    // endregion

    private static Answer dispatch(String method, String path, Map<String, String> query, String body) {
        Endpoint endpoint = routes.get(method + " " + path);
        if (endpoint == null) {
            return new Answer(
                404,
                -1,
                AgentResult.error(AgentErrors.notFound, "no such endpoint: " + method + " " + path)
            );
        }
        ServiceCall call = endpoint.route().prepare(query, body);
        return endpoint.clientThread() ? hop(call) : direct(call);
    }

    /**
     * Runs {@code call} on the handler thread and renders its own outcome. The tick is unknown
     * here — reading it is a client-thread read — so the envelope carries the same {@code -1} the
     * hopped path uses while no level is loaded.
     */
    private static Answer direct(ServiceCall call) {
        try {
            return new Answer(200, -1, call.call());
        } catch (Throwable t) {
            return new Answer(500, -1, AgentResult.error(AgentErrors.internal, describe(t)));
        }
    }

    /**
     * Runs {@code call} on the client thread and waits for it, enforcing the ten-second deadline.
     * The tick is read here, on the client thread, because it is client state: it is the level's
     * game time when a world is loaded and {@code -1} otherwise (including while the client is not
     * up at all).
     */
    private static Answer hop(ServiceCall call) {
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

    /**
     * The POST body as a JSON object. An empty body and {@code {}} are both read as an object
     * without any field, exactly as {@link #requireSelection} does, so a caller that sends nothing
     * still gets the ordinary 400 envelope for a missing field rather than a parse error.
     *
     * <p>Public, like the other parameter readers below: a namespace that registers its own routes
     * parses its request with these rather than reaching into this file.
     */
    public static JsonObject requireJsonObject(@Nullable String body) {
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
        return parsed.getAsJsonObject();
    }

    /** A required string field of a request body; absent or JSON null throws {@link BadRequest}. */
    public static String requireStringField(JsonObject body, String name) {
        String value = optionalStringField(body, name);
        if (value == null) {
            throw new BadRequest("missing required field: " + name);
        }
        return value;
    }

    /** An optional string field of a request body, or {@code null} when absent or JSON null. */
    public static @Nullable String optionalStringField(JsonObject body, String name) {
        JsonElement value = body.get(name);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new BadRequest("field '" + name + "' is not a string");
        }
        return value.getAsString();
    }

    /** A required integer field of a request body; absent or non-numeric throws {@link BadRequest}. */
    public static int requireIntField(JsonObject body, String name) {
        JsonElement value = body.get(name);
        if (value == null || value.isJsonNull()) {
            throw new BadRequest("missing required field: " + name);
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new BadRequest("field '" + name + "' is not an integer");
        }
        return value.getAsInt();
    }

    /** An optional integer field of a request body, or {@code null} when absent or JSON null. */
    public static @Nullable Integer optionalIntField(JsonObject body, String name) {
        JsonElement value = body.get(name);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new BadRequest("field '" + name + "' is not an integer");
        }
        return value.getAsInt();
    }

    /**
     * An optional long field of a request body, or {@code null} when absent or JSON null. A thread
     * id is a JDI {@code uniqueID}, which is a {@code long}, so the integer reader would silently
     * truncate the only handle {@code /debug/eval} has on a parked thread.
     */
    public static @Nullable Long optionalLongField(JsonObject body, String name) {
        JsonElement value = body.get(name);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new BadRequest("field '" + name + "' is not an integer");
        }
        return value.getAsLong();
    }

    /** An optional boolean field of a request body, falling back when absent or JSON null. */
    public static boolean optionalBoolField(JsonObject body, String name, boolean fallback) {
        JsonElement value = body.get(name);
        if (value == null || value.isJsonNull()) {
            return fallback;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new BadRequest("field '" + name + "' is not a boolean");
        }
        return value.getAsBoolean();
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

    /** A required integer query parameter; absent or non-numeric throws {@link BadRequest}. */
    public static int requireInt(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null) {
            throw new BadRequest("missing required parameter: " + name);
        }
        return parseInteger(name, value);
    }

    /** An optional integer query parameter, or {@code null} when absent. */
    public static @Nullable Integer optionalInt(Map<String, String> query, String name) {
        String value = query.get(name);
        return value == null ? null : parseInteger(name, value);
    }

    /** An optional numeric query parameter, or {@code null} when absent. */
    public static @Nullable Double optionalDouble(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("parameter '" + name + "' is not a number: " + value);
        }
    }

    /** An optional boolean query parameter, falling back when absent. */
    public static boolean optionalBool(Map<String, String> query, String name, boolean fallback) {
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

    /** A required integer query parameter, as a {@code long}. */
    public static long requireLong(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null) {
            throw new BadRequest("missing required parameter: " + name);
        }
        return parseLong(name, value);
    }

    /** An optional integer query parameter as a {@code long}, falling back when absent. */
    public static long optionalLong(Map<String, String> query, String name, long fallback) {
        String value = query.get(name);
        return value == null ? fallback : parseLong(name, value);
    }

    private static long parseLong(String name, String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("parameter '" + name + "' is not an integer: " + value);
        }
    }

    private static int parseInteger(String name, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("parameter '" + name + "' is not an integer: " + value);
        }
    }

    /** A required string query parameter; absent throws {@link BadRequest}. */
    public static String requireString(Map<String, String> query, String name) {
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
    public interface ServiceCall {
        AgentResult call();
    }

    /** One registered endpoint: how to prepare its call, and which thread runs it. */
    private record Endpoint(Route route, boolean clientThread) {}

    /** A dispatch outcome: the HTTP status, the client tick it was observed at, and the payload. */
    private record Answer(int status, long tick, AgentResult result) {}

    /**
     * A malformed request the handler renders as a 400 {@code BAD_REQUEST} envelope. Thrown from a
     * route's {@link Route#prepare} — or from one of the public parameter readers it calls — so a bad
     * parameter fails before the service call rather than as a 500.
     */
    public static final class BadRequest extends RuntimeException {

        private static final long serialVersionUID = 1L;

        /** A request-level failure with the message the caller will see. */
        public BadRequest(String message) {
            super(message);
        }
    }
}
