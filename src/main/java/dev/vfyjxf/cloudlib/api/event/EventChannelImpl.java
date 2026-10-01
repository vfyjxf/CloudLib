package dev.vfyjxf.cloudlib.api.event;

import dev.vfyjxf.cloudlib.api.util.MutableLists;
import org.eclipse.collections.api.factory.Maps;
import org.eclipse.collections.api.list.MutableList;
import org.eclipse.collections.api.map.MutableMap;

/**
 * The channel {@link EventChannel#create(EventHandler)} hands out: one lazily built event per
 * definition, the list of type checkers every definition must pass before its event is created, and
 * the handler the channel was made for. Never named by callers — the interface is the whole API.
 *
 * @param <T> the base type of the events
 */
final class EventChannelImpl<T> implements EventChannel<T> {

    private final EventHandler<T> handler;
    private final MutableMap<EventDefinition<?>, Event<?>> listeners = Maps.mutable.empty();
    private final MutableList<Checker<T>> checkers = MutableLists.empty();

    public EventChannelImpl(EventHandler<T> handler) {
        this.handler = handler;
    }

    @Override
    public EventHandler<T> handler() {
        return handler;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E extends T> Event<E> get(EventDefinition<E> definition) {
        if (!checkers.isEmpty() && checkers.noneSatisfy(checker -> checker.check(definition.type()))) {
            throw new IllegalArgumentException("Event type: " + definition.type() + " not allowed");
        }
        return (Event<E>) listeners.getIfAbsentPut(definition, definition::create);
    }

    @Override
    public void clearAllListeners() {
        for (Event<?> source : listeners) {
            source.clearListeners();
        }
    }

    @Override
    public void checkEvent(Checker<T> checker) {
        if (checkers.contains(checker)) {
            throw new IllegalArgumentException("Event checker already registered");
        }
        checkers.add(checker);
    }
}
