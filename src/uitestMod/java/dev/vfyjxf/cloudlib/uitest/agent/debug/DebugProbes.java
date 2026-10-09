package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.Field;
import com.sun.jdi.Location;
import com.sun.jdi.Method;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.request.AccessWatchpointRequest;
import com.sun.jdi.request.BreakpointRequest;
import com.sun.jdi.request.ClassPrepareRequest;
import com.sun.jdi.request.EventRequest;
import com.sun.jdi.request.EventRequestManager;
import com.sun.jdi.request.ModificationWatchpointRequest;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The breakpoint and watchpoint registry of one session, keyed by monotonically increasing ids.
 *
 * <p><b>PENDING to ARMED.</b> A probe usually names a class the VM has not loaded yet — the whole
 * point of arming one from an HTTP call is to catch something that happens later — so registration
 * cannot resolve a location immediately. A probe on a missing class therefore arms a
 * {@code ClassPrepareRequest} instead and sits {@code PENDING}; when the class prepares, the event
 * reader hands the new {@link ReferenceType} back here, the location is resolved and the probe
 * becomes {@code ARMED}. A class that <em>is</em> already loaded skips that and goes straight to
 * {@code ARMED}. A class that does load but has no such line, no such method, or an unreadable
 * field ends {@code FAILED} with the reason, rather than sitting pending forever: a probe that can
 * never fire is worse than one that says so.
 *
 * <p><b>Preparation never suspends.</b> The class-prepare request runs with
 * {@code SUSPEND_NONE} while hits run with {@code SUSPEND_EVENT_THREAD}. Resolving a location and
 * creating the real request needs no suspended thread, and the thread that triggers a class load is
 * frequently the render thread; paying a suspend-and-resume there would stall the client for
 * bookkeeping nobody is waiting on. A hit, by contrast, must be suspended to read its frames and
 * locals at all.
 *
 * <p><b>Locking.</b> One lock guards the registry. The HTTP thread adds and removes probes under
 * it; the event reader takes it only to arm a prepared class, and never while capturing frames —
 * capture talks to a suspended thread and must not be able to block probe registration. Requests
 * are deleted on the way out so a removed probe stops firing at once.
 *
 * <p><b>Ownership.</b> Every probe records the scope that registered it, and every read, remove and
 * hit report that owner: a listing returns one scope's probes, a remove of another scope's id reads
 * as absent, and the event a hit becomes is stamped with the owner. Probes are also deleted in
 * bulk by scope, which is what closing or expiring a scope does.
 */
public final class DebugProbes {

    /** The probe is registered, its class is not loaded yet, and no location is bound. */
    static final String statePending = "PENDING";

    /** The probe has a live request and will fire. */
    static final String stateArmed = "ARMED";

    /** The class loaded but the probe could not be bound; {@code error} says why. */
    static final String stateFailed = "FAILED";

    private final VirtualMachine vm;

    private final Map<Integer, Breakpoint> breakpoints = new LinkedHashMap<>();

    private final Map<Integer, Watchpoint> watchpoints = new LinkedHashMap<>();

    private final Object lock = new Object();

    private int nextId = 1;

    DebugProbes(VirtualMachine vm) {
        this.vm = vm;
    }

    /**
     * Registers a breakpoint owned by {@code scope}, resolving it at once when its class is already
     * loaded.
     *
     * @return the probe's descriptor, or {@link AgentErrors#badRequest} when the target is
     *     under-specified or over-specified
     */
    public AgentResult addBreakpoint(
        int scope,
        String className,
        @Nullable Integer line,
        @Nullable String method,
        boolean hold
    ) {
        if (className.isBlank()) {
            return AgentResult.error(AgentErrors.badRequest, "field 'className' is blank");
        }
        if (line == null && method == null) {
            return AgentResult.error(AgentErrors.badRequest, "a breakpoint needs a line or a method");
        }
        if (line != null && method != null) {
            return AgentResult.error(AgentErrors.badRequest, "a breakpoint takes a line or a method, not both");
        }
        synchronized (lock) {
            Breakpoint probe = new Breakpoint(nextId++, scope, className, line, method, hold);
            breakpoints.put(probe.id, probe);
            ReferenceType loaded = loadedClass(className);
            if (loaded == null) {
                probe.prepareRequest = prepareRequest(className);
            } else {
                arm(probe, loaded);
            }
            return AgentResult.ok(describe(probe));
        }
    }

    /**
     * Deletes one breakpoint owned by {@code scope} and its requests. A probe owned by another
     * scope reads as absent, which is how one caller cannot delete another's.
     */
    public AgentResult removeBreakpoint(int scope, int id) {
        synchronized (lock) {
            Breakpoint probe = breakpoints.get(id);
            if (probe == null || probe.scope != scope) {
                return AgentResult.error(AgentErrors.notFound, "no breakpoint with id " + id);
            }
            breakpoints.remove(id);
            delete(probe.request);
            delete(probe.prepareRequest);
            return AgentResult.ok(breakpointsResponse(scope));
        }
    }

    /** Every breakpoint owned by {@code scope} with its state, wrapped as {@code {breakpoints: [...]}}. */
    public JsonObject breakpointsResponse(int scope) {
        JsonObject json = new JsonObject();
        json.add("breakpoints", breakpointsArray(scope));
        return json;
    }

    /** Every breakpoint owned by {@code scope} with its state. */
    public JsonArray breakpointsArray(int scope) {
        synchronized (lock) {
            JsonArray list = new JsonArray();
            for (Breakpoint probe : breakpoints.values()) {
                if (probe.scope == scope) {
                    list.add(describe(probe));
                }
            }
            return list;
        }
    }

    /** How many breakpoints {@code scope} owns. */
    public int breakpointCount(int scope) {
        synchronized (lock) {
            int count = 0;
            for (Breakpoint probe : breakpoints.values()) {
                if (probe.scope == scope) {
                    count++;
                }
            }
            return count;
        }
    }

    /**
     * Registers an access and/or modification watchpoint owned by {@code scope}, resolving it at
     * once when its class is already loaded.
     *
     * @return the probe's descriptor, or {@link AgentErrors#badRequest} when neither kind is
     *     selected or the target is blank
     */
    public AgentResult addWatchpoint(int scope, String className, String field, boolean access, boolean modify) {
        if (className.isBlank()) {
            return AgentResult.error(AgentErrors.badRequest, "field 'className' is blank");
        }
        if (field.isBlank()) {
            return AgentResult.error(AgentErrors.badRequest, "field 'field' is blank");
        }
        if (!access && !modify) {
            return AgentResult.error(AgentErrors.badRequest, "a watchpoint needs access, modify, or both");
        }
        synchronized (lock) {
            Watchpoint probe = new Watchpoint(nextId++, scope, className, field, access, modify);
            watchpoints.put(probe.id, probe);
            ReferenceType loaded = loadedClass(className);
            if (loaded == null) {
                probe.prepareRequest = prepareRequest(className);
            } else {
                arm(probe, loaded);
            }
            return AgentResult.ok(describe(probe));
        }
    }

    /** Deletes one watchpoint owned by {@code scope} and its requests. */
    public AgentResult removeWatchpoint(int scope, int id) {
        synchronized (lock) {
            Watchpoint probe = watchpoints.get(id);
            if (probe == null || probe.scope != scope) {
                return AgentResult.error(AgentErrors.notFound, "no watchpoint with id " + id);
            }
            watchpoints.remove(id);
            for (EventRequest request : probe.requests) {
                delete(request);
            }
            delete(probe.prepareRequest);
            return AgentResult.ok(watchpointsResponse(scope));
        }
    }

    /** Every watchpoint owned by {@code scope} with its state, wrapped as {@code {watchpoints: [...]}}. */
    public JsonObject watchpointsResponse(int scope) {
        JsonObject json = new JsonObject();
        json.add("watchpoints", watchpointsArray(scope));
        return json;
    }

    /** Every watchpoint owned by {@code scope} with its state. */
    public JsonArray watchpointsArray(int scope) {
        synchronized (lock) {
            JsonArray list = new JsonArray();
            for (Watchpoint probe : watchpoints.values()) {
                if (probe.scope == scope) {
                    list.add(describe(probe));
                }
            }
            return list;
        }
    }

    /** How many watchpoints {@code scope} owns. */
    public int watchpointCount(int scope) {
        synchronized (lock) {
            int count = 0;
            for (Watchpoint probe : watchpoints.values()) {
                if (probe.scope == scope) {
                    count++;
                }
            }
            return count;
        }
    }

    /**
     * Deletes every breakpoint and watchpoint owned by {@code scope} and returns how many probes
     * went. This is the resource half of closing a scope, and of reclaiming one whose TTL expired.
     */
    public int removeByScope(int scope) {
        synchronized (lock) {
            int removed = 0;
            Iterator<Map.Entry<Integer, Breakpoint>> breakpointIds = breakpoints.entrySet().iterator();
            while (breakpointIds.hasNext()) {
                Breakpoint probe = breakpointIds.next().getValue();
                if (probe.scope == scope) {
                    delete(probe.request);
                    delete(probe.prepareRequest);
                    breakpointIds.remove();
                    removed++;
                }
            }
            Iterator<Map.Entry<Integer, Watchpoint>> watchpointIds = watchpoints.entrySet().iterator();
            while (watchpointIds.hasNext()) {
                Watchpoint probe = watchpointIds.next().getValue();
                if (probe.scope == scope) {
                    for (EventRequest request : probe.requests) {
                        delete(request);
                    }
                    delete(probe.prepareRequest);
                    watchpointIds.remove();
                    removed++;
                }
            }
            return removed;
        }
    }

    /**
     * The probe behind a fired request, or {@code null} for a request this registry does not own.
     * {@link Hit#hold()} is false for watchpoints, whose schema carries no hold flag. The hit's
     * scope is the probe's owner, which is how the event the hit becomes is stamped.
     */
    @Nullable
    Hit hitOf(EventRequest request) {
        synchronized (lock) {
            for (Breakpoint probe : breakpoints.values()) {
                if (probe.request == request) {
                    return new Hit(probe.id, probe.scope, probe.hold);
                }
            }
            for (Watchpoint probe : watchpoints.values()) {
                for (EventRequest candidate : probe.requests) {
                    if (candidate == request) {
                        return new Hit(probe.id, probe.scope, false);
                    }
                }
            }
        }
        return null;
    }

    /** Arms every pending probe whose class just prepared. Called on the event reader thread. */
    void onClassPrepare(ReferenceType prepared) {
        synchronized (lock) {
            for (Breakpoint probe : breakpoints.values()) {
                if (statePending.equals(probe.state) && probe.className.equals(prepared.name())) {
                    delete(probe.prepareRequest);
                    probe.prepareRequest = null;
                    arm(probe, prepared);
                }
            }
            for (Watchpoint probe : watchpoints.values()) {
                if (statePending.equals(probe.state) && probe.className.equals(prepared.name())) {
                    delete(probe.prepareRequest);
                    probe.prepareRequest = null;
                    arm(probe, prepared);
                }
            }
        }
    }

    /** Deletes every request and forgets every probe. */
    void clear() {
        synchronized (lock) {
            for (Breakpoint probe : breakpoints.values()) {
                delete(probe.request);
                delete(probe.prepareRequest);
            }
            for (Watchpoint probe : watchpoints.values()) {
                for (EventRequest request : probe.requests) {
                    delete(request);
                }
                delete(probe.prepareRequest);
            }
            breakpoints.clear();
            watchpoints.clear();
        }
    }

    private void arm(Breakpoint probe, ReferenceType type) {
        Location location = locate(type, probe.line, probe.method);
        if (location == null) {
            probe.state = stateFailed;
            probe.error = probe.line != null
                    ? type.name() + " has no executable location on line " + probe.line
                    : type.name() + " has no method named " + probe.method;
            return;
        }
        try {
            BreakpointRequest request = vm.eventRequestManager().createBreakpointRequest(location);
            request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
            request.enable();
            probe.request = request;
            probe.state = stateArmed;
        } catch (RuntimeException e) {
            probe.state = stateFailed;
            probe.error = e.toString();
        }
    }

    private void arm(Watchpoint probe, ReferenceType type) {
        Field field = type.fieldByName(probe.field);
        if (field == null) {
            probe.state = stateFailed;
            probe.error = type.name() + " has no field named " + probe.field;
            return;
        }
        EventRequestManager requests = vm.eventRequestManager();
        try {
            if (probe.access) {
                AccessWatchpointRequest request = requests.createAccessWatchpointRequest(field);
                request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
                request.enable();
                probe.requests.add(request);
            }
            if (probe.modify) {
                ModificationWatchpointRequest request = requests.createModificationWatchpointRequest(field);
                request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
                request.enable();
                probe.requests.add(request);
            }
            probe.state = stateArmed;
        } catch (RuntimeException e) {
            for (EventRequest request : probe.requests) {
                delete(request);
            }
            probe.requests.clear();
            probe.state = stateFailed;
            probe.error = e.toString();
        }
    }

    private @Nullable ReferenceType loadedClass(String className) {
        List<ReferenceType> loaded = vm.classesByName(className);
        return loaded.isEmpty() ? null : loaded.get(0);
    }

    private ClassPrepareRequest prepareRequest(String className) {
        ClassPrepareRequest request = vm.eventRequestManager().createClassPrepareRequest();
        request.addClassFilter(className);
        request.setSuspendPolicy(EventRequest.SUSPEND_NONE);
        request.enable();
        return request;
    }

    private void delete(@Nullable EventRequest request) {
        if (request == null) {
            return;
        }
        try {
            vm.eventRequestManager().deleteEventRequest(request);
        } catch (RuntimeException ignored) {
            // The request is gone with its VM, which is exactly what was wanted.
        }
    }

    /**
     * The location a probe asks for: the first location mapped to the line, or the first executable
     * location of the first same-named method. A line maps to several locations when several
     * statements share it and a method has none when it is abstract or native, so both answers can
     * legitimately be empty.
     */
    private static @Nullable Location locate(ReferenceType type, @Nullable Integer line, @Nullable String method) {
        if (line != null) {
            try {
                List<Location> locations = type.locationsOfLine(line);
                return locations.isEmpty() ? null : locations.get(0);
            } catch (AbsentInformationException e) {
                return null;
            }
        }
        if (method == null) {
            return null;
        }
        for (Method candidate : type.methodsByName(method)) {
            Location location = firstLocation(candidate);
            if (location != null) {
                return location;
            }
        }
        return null;
    }

    private static @Nullable Location firstLocation(Method method) {
        try {
            List<Location> lines = method.allLineLocations();
            if (!lines.isEmpty()) {
                return lines.get(0);
            }
        } catch (AbsentInformationException ignored) {
            // Compiled without line numbers: fall through to the method's own location.
        }
        return method.location();
    }

    private static JsonObject describe(Breakpoint probe) {
        JsonObject json = new JsonObject();
        json.addProperty("id", probe.id);
        json.addProperty("className", probe.className);
        json.addProperty("line", probe.line);
        json.addProperty("method", probe.method);
        json.addProperty("hold", probe.hold);
        json.addProperty("state", probe.state);
        if (probe.error != null) {
            json.addProperty("error", probe.error);
        }
        return json;
    }

    private static JsonObject describe(Watchpoint probe) {
        JsonObject json = new JsonObject();
        json.addProperty("id", probe.id);
        json.addProperty("className", probe.className);
        json.addProperty("field", probe.field);
        json.addProperty("access", probe.access);
        json.addProperty("modify", probe.modify);
        json.addProperty("state", probe.state);
        if (probe.error != null) {
            json.addProperty("error", probe.error);
        }
        return json;
    }

    /** The probe a fired request belongs to, as plain values the event reader can act on. */
    record Hit(int probeId, int scope, boolean hold) {}

    /** One registered breakpoint and the requests that make it real. */
    private static final class Breakpoint {

        private final int id;
        private final int scope;
        private final String className;
        private final @Nullable Integer line;
        private final @Nullable String method;
        private final boolean hold;
        private String state = statePending;
        private @Nullable String error;
        private @Nullable ClassPrepareRequest prepareRequest;
        private @Nullable BreakpointRequest request;

        private Breakpoint(
            int id,
            int scope,
            String className,
            @Nullable Integer line,
            @Nullable String method,
            boolean hold
        ) {
            this.id = id;
            this.scope = scope;
            this.className = className;
            this.line = line;
            this.method = method;
            this.hold = hold;
        }
    }

    /** One registered watchpoint, holding whichever of its two request kinds are enabled. */
    private static final class Watchpoint {

        private final int id;
        private final int scope;
        private final String className;
        private final String field;
        private final boolean access;
        private final boolean modify;
        private final List<EventRequest> requests = new ArrayList<>();
        private String state = statePending;
        private @Nullable String error;
        private @Nullable ClassPrepareRequest prepareRequest;

        private Watchpoint(int id, int scope, String className, String field, boolean access, boolean modify) {
            this.id = id;
            this.scope = scope;
            this.className = className;
            this.field = field;
            this.access = access;
            this.modify = modify;
        }
    }
}
