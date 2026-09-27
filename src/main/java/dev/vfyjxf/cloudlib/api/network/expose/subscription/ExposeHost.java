package dev.vfyjxf.cloudlib.api.network.expose.subscription;

/**
 * The server-side half of a subject: what is being served, the channels it declares, and whether it
 * is still there. A host that stops being alive takes its channels away from every viewer.
 */
public interface ExposeHost {

    /**
     * @return the subject this host serves
     */
    ExposeSubject<?> subject();

    /**
     * @return the channels this host declares, in the order it declared them
     */
    ExposeCatalog catalog();

    /**
     * @return whether the host is still there
     */
    boolean alive();
}
