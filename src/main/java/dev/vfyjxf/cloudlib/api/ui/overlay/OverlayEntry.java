package dev.vfyjxf.cloudlib.api.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * @param <T> the overlay widget type created by the provider
 */
public record OverlayEntry<T extends Widget>(
    Namespace id,
    OverlayScope scope,
    OverlayProvider<T> provider,
    @Nullable OverlayExclusion<T> exclusion,
    Supplier<UiDensityPolicy> densityPolicySupplier,
    @Nullable ScreenExclusionQuery screenExclusionQuery
) {

    private static final Supplier<UiDensityPolicy> defaultDensitySupplier = UiDensityPolicy::followVanilla;

    public OverlayEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(provider, "provider");
        densityPolicySupplier = densityPolicySupplier == null ? defaultDensitySupplier : densityPolicySupplier;
    }

    public OverlayEntry(
        Namespace id,
        OverlayScope scope,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion,
        Supplier<UiDensityPolicy> densityPolicySupplier
    ) {
        this(id, scope, provider, exclusion, densityPolicySupplier, null);
    }

    public OverlayEntry(
        Namespace id,
        OverlayScope scope,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        this(id, scope, provider, exclusion, defaultDensitySupplier, null);
    }

    public OverlayEntry(
        Namespace id,
        OverlayScope scope,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion,
        UiDensityPolicy densityPolicy
    ) {
        this(
            id,
            scope,
            provider,
            exclusion,
            densityPolicy == null ? defaultDensitySupplier : () -> densityPolicy,
            null
        );
    }

    /**
     * Resolves this overlay's current {@link UiDensityPolicy}.
     */
    public UiDensityPolicy densityPolicy() {
        UiDensityPolicy resolved = densityPolicySupplier.get();
        return resolved == null ? UiDensityPolicy.followVanilla() : resolved;
    }

    /**
     * Returns a copy of this entry using a fixed {@link UiDensityPolicy}.
     */
    public OverlayEntry<T> withDensityPolicy(UiDensityPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new OverlayEntry<>(id, scope, provider, exclusion, () -> policy, screenExclusionQuery);
    }

    /**
     * Returns a copy of this entry whose {@link UiDensityPolicy} is resolved dynamically
     * (for example, from a live client config setting).
     */
    public OverlayEntry<T> withDensityPolicy(Supplier<UiDensityPolicy> policySupplier) {
        return new OverlayEntry<>(
            id,
            scope,
            provider,
            exclusion,
            Objects.requireNonNull(policySupplier, "policySupplier"),
            screenExclusionQuery
        );
    }

    /**
     * Opts this overlay into stencil-based screen region sensing using {@code query}.
     * Capture only runs on screens where this overlay is actually attached.
     */
    public OverlayEntry<T> withScreenExclusionSensing(ScreenExclusionQuery query) {
        Objects.requireNonNull(query, "query");
        return new OverlayEntry<>(id, scope, provider, exclusion, densityPolicySupplier, query);
    }

    /**
     * Opts this overlay into stencil-based screen region sensing with default query settings.
     */
    public OverlayEntry<T> withScreenExclusionSensing() {
        return withScreenExclusionSensing(ScreenExclusionQuery.defaults());
    }

    public static <T extends Widget> OverlayEntry<T> screen(String id, OverlayProvider<T> provider) {
        return screen(Namespace.parse(id), provider, null);
    }

    public static <T extends Widget> OverlayEntry<T> screen(Namespace id, OverlayProvider<T> provider) {
        return screen(id, provider, null);
    }

    public static <T extends Widget> OverlayEntry<T> screen(
        String id,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return screen(Namespace.parse(id), provider, exclusion);
    }

    public static <T extends Widget> OverlayEntry<T> screen(
        Namespace id,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return new OverlayEntry<>(id, OverlayScope.screen, provider, exclusion);
    }

    public static <T extends Widget> OverlayEntry<T> global(String id, OverlayProvider<T> provider) {
        return global(Namespace.parse(id), provider, null);
    }

    public static <T extends Widget> OverlayEntry<T> global(Namespace id, OverlayProvider<T> provider) {
        return global(id, provider, null);
    }

    public static <T extends Widget> OverlayEntry<T> global(
        String id,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return global(Namespace.parse(id), provider, exclusion);
    }

    public static <T extends Widget> OverlayEntry<T> global(
        Namespace id,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return new OverlayEntry<>(id, OverlayScope.global, provider, exclusion);
    }

    public static <T extends Widget> OverlayEntry<T> of(
        String id,
        OverlayScope scope,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return of(Namespace.parse(id), scope, provider, exclusion);
    }

    public static <T extends Widget> OverlayEntry<T> of(
        Namespace id,
        OverlayScope scope,
        OverlayProvider<T> provider,
        @Nullable OverlayExclusion<T> exclusion
    ) {
        return new OverlayEntry<>(id, scope, provider, exclusion);
    }
}
