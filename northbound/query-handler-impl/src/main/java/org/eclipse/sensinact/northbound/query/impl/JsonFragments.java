/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
*
* Contributors:
*   Kentyou - initial implementation
**********************************************************************/
package org.eclipse.sensinact.northbound.query.impl;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.eclipse.sensinact.core.snapshot.ProviderSnapshot;
import org.eclipse.sensinact.northbound.query.dto.result.CompleteProviderDescriptionDTO;
import org.eclipse.sensinact.northbound.query.dto.result.SnapshotProviderDTO;

import com.fasterxml.jackson.annotation.JsonValue;

import tools.jackson.core.io.SerializedString;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.util.RawValue;

/**
 * The JSON of each provider of a result, kept with the snapshot it was written from for as long as the snapshot
 * lives. The twin gives the same immutable snapshot of a provider again while the provider does not change, so its
 * JSON is written once rather than for each request.
 */
final class JsonFragments {

    /** Configured as the mappers of the REST and WebSocket northbounds, which write the results */
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .configure(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS, false).build();

    /**
     * By snapshot, compared by identity: a snapshot may compare by value, and the hash code of linked snapshots
     * follows their links. The keys are weak, so that the JSON goes with its snapshot.
     */
    private final Map<SnapshotKey, Map<String, Object>> fragments = new ConcurrentHashMap<>();

    /** The keys of the snapshots that were collected */
    private final ReferenceQueue<ProviderSnapshot> collected = new ReferenceQueue<>();

    /**
     * Gets the DTO of a provider of a snapshot result, made and written when first asked for
     *
     * @param snapshot the immutable snapshot of the provider
     * @param key      what the DTO depends on besides the snapshot, such as the options of the query
     * @param dto      makes the DTO
     * @return a DTO with its fields set, which is written as the JSON kept with it: it must not be changed
     */
    SnapshotProviderDTO snapshotProvider(final ProviderSnapshot snapshot, final String key,
            final Supplier<SnapshotProviderDTO> dto) {
        return get(snapshot, key, () -> {
            final SnapshotProviderDTO made = dto.get();
            return new WrittenSnapshotProviderDTO(made, write(made));
        });
    }

    /**
     * Gets the DTO of a provider of a listing, made and written when first asked for
     *
     * @param snapshot the immutable snapshot of the provider
     * @param key      what the DTO depends on besides the snapshot, such as the options of the query
     * @param dto      makes the DTO
     * @return a DTO with its fields set, which is written as the JSON kept with it: it must not be changed
     */
    CompleteProviderDescriptionDTO providerDescription(final ProviderSnapshot snapshot, final String key,
            final Supplier<CompleteProviderDescriptionDTO> dto) {
        return get(snapshot, key, () -> {
            final CompleteProviderDescriptionDTO made = dto.get();
            return new WrittenProviderDescriptionDTO(made, write(made));
        });
    }

    @SuppressWarnings("unchecked")
    private <T> T get(final ProviderSnapshot snapshot, final String key, final Supplier<T> written) {
        Reference<? extends ProviderSnapshot> gone;
        while ((gone = collected.poll()) != null) {
            fragments.remove(gone);
        }
        final Map<String, Object> known = fragments.computeIfAbsent(new SnapshotKey(snapshot, collected),
                k -> new ConcurrentHashMap<>());
        return (T) known.computeIfAbsent(key, k -> written.get());
    }

    /** A weak reference to a snapshot, equal to another one to the same snapshot */
    private static final class SnapshotKey extends WeakReference<ProviderSnapshot> {
        private final int hash;

        SnapshotKey(final ProviderSnapshot snapshot, final ReferenceQueue<ProviderSnapshot> queue) {
            super(snapshot, queue);
            this.hash = System.identityHashCode(snapshot);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            // A collected key is only equal to itself, so that it can be removed
            final ProviderSnapshot snapshot = get();
            return snapshot != null && other instanceof SnapshotKey key && key.get() == snapshot;
        }
    }

    private static RawValue write(final Object dto) {
        return new RawValue(new SerializedString(MAPPER.writeValueAsString(dto)));
    }

    /**
     * A provider of a snapshot result, with the fields of the DTO it was made from, written as the JSON of that DTO
     */
    public static final class WrittenSnapshotProviderDTO extends SnapshotProviderDTO {
        private final RawValue raw;

        WrittenSnapshotProviderDTO(final SnapshotProviderDTO dto, final RawValue raw) {
            this.name = dto.name;
            this.modelName = dto.modelName;
            this.modelPackageUri = dto.modelPackageUri;
            this.services = dto.services;
            this.linkedProviders = dto.linkedProviders;
            this.raw = raw;
        }

        @JsonValue
        public RawValue raw() {
            return raw;
        }
    }

    /**
     * A provider of a listing, with the fields of the DTO it was made from, written as the JSON of that DTO
     */
    public static final class WrittenProviderDescriptionDTO extends CompleteProviderDescriptionDTO {
        private final RawValue raw;

        WrittenProviderDescriptionDTO(final CompleteProviderDescriptionDTO dto, final RawValue raw) {
            this.name = dto.name;
            this.location = dto.location;
            this.icon = dto.icon;
            this.friendlyName = dto.friendlyName;
            this.services = dto.services;
            this.linkedProviders = dto.linkedProviders;
            this.raw = raw;
        }

        @JsonValue
        public RawValue raw() {
            return raw;
        }
    }
}
