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

import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.eclipse.sensinact.core.snapshot.ProviderSnapshot;
import org.eclipse.sensinact.northbound.query.dto.result.CompleteProviderDescriptionDTO;
import org.eclipse.sensinact.northbound.query.dto.result.SnapshotProviderDTO;

import com.fasterxml.jackson.annotation.JsonValue;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.SerializedString;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.ser.std.StdSerializer;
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
    private final Map<Object, Map<String, Object>> fragments = new ConcurrentHashMap<>();

    /** The keys of the snapshots that were collected */
    private final ReferenceQueue<ProviderSnapshot> collected = new ReferenceQueue<>();

    /** The last results of each key, to write the same result again in one copy */
    private final Map<String, Runs> runs = new ConcurrentHashMap<>();

    /**
     * The providers of a snapshot result
     *
     * @param key  the key of the fragments of the result
     * @param size the number of providers
     * @return an empty map of the providers, to fill with the fragments of this key
     */
    WrittenProviders providers(final String key, final int size) {
        return new WrittenProviders(size, runs.computeIfAbsent(key, k -> new Runs()));
    }

    /**
     * The providers of a description result
     *
     * @param key  the key of the fragments of the result
     * @param size the number of providers
     * @return an empty list of the providers, to fill with the fragments of this key
     */
    WrittenDescriptions descriptions(final String key, final int size) {
        return new WrittenDescriptions(size, runs.computeIfAbsent(key, k -> new Runs()));
    }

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
            return new WrittenSnapshotProviderDTO(made, entry(made.name, made));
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
            return new WrittenProviderDescriptionDTO(made, entry(null, made));
        });
    }

    @SuppressWarnings("unchecked")
    private <T> T get(final ProviderSnapshot snapshot, final String key, final Supplier<T> written) {
        Reference<? extends ProviderSnapshot> gone;
        while ((gone = collected.poll()) != null) {
            fragments.remove(gone);
        }
        // Looked up without making a reference: one is made only for a new snapshot
        Map<String, Object> known = fragments.get(new Probe(snapshot));
        if (known == null) {
            known = fragments.computeIfAbsent(new SnapshotKey(snapshot, collected), k -> new ConcurrentHashMap<>());
        }
        final Object found = known.get(key);
        return (T) (found != null ? found : known.computeIfAbsent(key, k -> written.get()));
    }

    /** A snapshot to look up, equal to its key */
    private record Probe(ProviderSnapshot snapshot) {
        @Override
        public int hashCode() {
            return System.identityHashCode(snapshot);
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof SnapshotKey key && key.get() == snapshot;
        }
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

    /**
     * The JSON of a value, after its name and a colon when it has one: the results are written as runs of these
     */
    private static Written entry(final String name, final Object dto) {
        final String value = MAPPER.writeValueAsString(dto);
        if (name == null) {
            return new Written(new SerializedString(value), 0);
        }
        final String prefix = MAPPER.writeValueAsString(name) + ':';
        return new Written(new SerializedString(prefix + value), prefix.length());
    }

    /**
     * Writes the entries of a result, separated by commas: the generator does not see them, so the commas are ours
     */
    private static void writeRun(final JsonGenerator gen, final Runs runs, final Written[] parts) {
        final SerializableString run = runs == null ? null : runs.find(parts);
        if (run != null) {
            gen.writeRaw(run);
            return;
        }
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                gen.writeRaw(',');
            }
            gen.writeRaw(parts[i].entry());
        }
    }

    /**
     * The last results of a key. A result made of the same fragments, in the same order, as one of the last ones
     * is the same JSON: from its second time, it is kept joined and written in one copy. Snapshots are kept until
     * they change, so a repeated request for providers that did not change gives the same fragments.
     */
    static final class Runs {
        /** Different requests can use the same key: a few of them are kept */
        private static final int KEPT = 2;

        /** Larger results are not kept joined */
        private static final int MAX_BYTES = 64 * 1024 * 1024;

        /** The last results, the most recent first, guarded by this */
        private final Deque<Run> kept = new ArrayDeque<>(KEPT + 1);

        SerializableString find(final Written[] parts) {
            final int hash = hash(parts);
            final Run seen;
            synchronized (this) {
                seen = match(parts, hash);
                if (seen == null) {
                    kept.addFirst(new Run(parts, hash));
                    if (kept.size() > KEPT) {
                        kept.removeLast();
                    }
                    return null;
                }
            }
            RawBytes bytes = seen.bytes;
            if (bytes == null) {
                bytes = join(parts);
                seen.bytes = bytes;
            }
            return bytes;
        }

        private Run match(final Written[] parts, final int hash) {
            for (Iterator<Run> it = kept.iterator(); it.hasNext();) {
                final Run run = it.next();
                if (run.matches(parts, hash)) {
                    it.remove();
                    kept.addFirst(run);
                    return run;
                }
            }
            return null;
        }

        private static int hash(final Written[] parts) {
            int hash = parts.length;
            for (Written part : parts) {
                hash = 31 * hash + System.identityHashCode(part);
            }
            return hash;
        }

        private static RawBytes join(final Written[] parts) {
            long size = Math.max(0, parts.length - 1);
            for (Written part : parts) {
                size += part.entry().asUnquotedUTF8().length;
            }
            if (size > MAX_BYTES) {
                return null;
            }
            final byte[] joined = new byte[(int) size];
            int at = 0;
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    joined[at++] = ',';
                }
                final byte[] bytes = parts[i].entry().asUnquotedUTF8();
                System.arraycopy(bytes, 0, joined, at, bytes.length);
                at += bytes.length;
            }
            return new RawBytes(joined);
        }
    }

    /** The fragments of a result */
    private static final class Run {
        private final Written[] parts;
        private final int hash;
        private volatile RawBytes bytes;

        Run(final Written[] parts, final int hash) {
            this.parts = parts;
            this.hash = hash;
        }

        boolean matches(final Written[] others, final int otherHash) {
            if (hash != otherHash || parts.length != others.length) {
                return false;
            }
            for (int i = 0; i < parts.length; i++) {
                if (parts[i] != others[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    /** JSON already encoded in UTF-8, written by a copy: a text is made only for a generator of characters */
    private static final class RawBytes implements SerializableString {
        private final byte[] utf8;
        private volatile SerializedString text;

        RawBytes(final byte[] utf8) {
            this.utf8 = utf8;
        }

        private SerializedString text() {
            SerializedString made = text;
            if (made == null) {
                made = new SerializedString(new String(utf8, StandardCharsets.UTF_8));
                text = made;
            }
            return made;
        }

        @Override
        public String getValue() {
            return text().getValue();
        }

        @Override
        public int charLength() {
            return text().charLength();
        }

        @Override
        public char[] asQuotedChars() {
            return text().asQuotedChars();
        }

        @Override
        public byte[] asUnquotedUTF8() {
            return utf8;
        }

        @Override
        public byte[] asQuotedUTF8() {
            return text().asQuotedUTF8();
        }

        @Override
        public int appendQuotedUTF8(final byte[] buffer, final int offset) {
            return text().appendQuotedUTF8(buffer, offset);
        }

        @Override
        public int appendQuoted(final char[] buffer, final int offset) {
            return text().appendQuoted(buffer, offset);
        }

        @Override
        public int appendUnquotedUTF8(final byte[] buffer, final int offset) {
            if (offset + utf8.length > buffer.length) {
                return -1;
            }
            System.arraycopy(utf8, 0, buffer, offset, utf8.length);
            return utf8.length;
        }

        @Override
        public int appendUnquoted(final char[] buffer, final int offset) {
            return text().appendUnquoted(buffer, offset);
        }

        @Override
        public int writeQuotedUTF8(final OutputStream out) throws IOException {
            return text().writeQuotedUTF8(out);
        }

        @Override
        public int writeUnquotedUTF8(final OutputStream out) throws IOException {
            out.write(utf8);
            return utf8.length;
        }

        @Override
        public int putQuotedUTF8(final ByteBuffer buffer) throws IOException {
            return text().putQuotedUTF8(buffer);
        }

        @Override
        public int putUnquotedUTF8(final ByteBuffer buffer) throws IOException {
            if (utf8.length > buffer.remaining()) {
                return -1;
            }
            buffer.put(utf8);
            return utf8.length;
        }
    }

    /** The JSON of a value, with the name before it in an object */
    private record Written(SerializedString entry, int valueStart) {
        RawValue value() {
            return new RawValue(valueStart == 0 ? entry.getValue() : entry.getValue().substring(valueStart));
        }
    }

    /**
     * The providers of a snapshot result: when they were all written before, the entries are copied as they are
     */
    @JsonSerialize(using = WrittenProviders.Serializer.class)
    static final class WrittenProviders extends HashMap<String, SnapshotProviderDTO> {
        private static final long serialVersionUID = 1L;

        private final transient Runs runs;

        WrittenProviders(final int size, final Runs runs) {
            super(size * 4 / 3 + 1);
            this.runs = runs;
        }

        static final class Serializer extends StdSerializer<WrittenProviders> {
            Serializer() {
                super(WrittenProviders.class);
            }

            @Override
            public void serialize(final WrittenProviders value, final JsonGenerator gen,
                    final SerializationContext ctxt) {
                gen.writeStartObject(value);
                Written[] parts = new Written[value.size()];
                int i = 0;
                for (Map.Entry<String, SnapshotProviderDTO> e : value.entrySet()) {
                    if (!(e.getValue() instanceof WrittenSnapshotProviderDTO w) || !e.getKey().equals(w.name)) {
                        parts = null;
                        break;
                    }
                    parts[i++] = w.written;
                }
                if (parts != null) {
                    writeRun(gen, value.runs, parts);
                } else {
                    for (Map.Entry<String, SnapshotProviderDTO> e : value.entrySet()) {
                        gen.writeName(e.getKey());
                        ctxt.writeValue(gen, e.getValue());
                    }
                }
                gen.writeEndObject();
            }
        }
    }

    /**
     * The providers of a description result, written as runs of their JSON
     */
    @JsonSerialize(using = WrittenDescriptions.Serializer.class)
    static final class WrittenDescriptions extends ArrayList<CompleteProviderDescriptionDTO> {
        private static final long serialVersionUID = 1L;

        private final transient Runs runs;

        WrittenDescriptions(final int size, final Runs runs) {
            super(size);
            this.runs = runs;
        }

        static final class Serializer extends StdSerializer<WrittenDescriptions> {
            Serializer() {
                super(WrittenDescriptions.class);
            }

            @Override
            public void serialize(final WrittenDescriptions value, final JsonGenerator gen,
                    final SerializationContext ctxt) {
                gen.writeStartArray(value, value.size());
                Written[] parts = new Written[value.size()];
                int i = 0;
                for (CompleteProviderDescriptionDTO dto : value) {
                    if (!(dto instanceof WrittenProviderDescriptionDTO w)) {
                        parts = null;
                        break;
                    }
                    parts[i++] = w.written;
                }
                if (parts != null) {
                    writeRun(gen, value.runs, parts);
                } else {
                    for (CompleteProviderDescriptionDTO dto : value) {
                        ctxt.writeValue(gen, dto);
                    }
                }
                gen.writeEndArray();
            }
        }
    }

    /**
     * A provider of a snapshot result, with the fields of the DTO it was made from, written as the JSON of that DTO
     */
    public static final class WrittenSnapshotProviderDTO extends SnapshotProviderDTO {
        private final Written written;

        WrittenSnapshotProviderDTO(final SnapshotProviderDTO dto, final Written written) {
            this.name = dto.name;
            this.modelName = dto.modelName;
            this.modelPackageUri = dto.modelPackageUri;
            this.services = dto.services;
            this.linkedProviders = dto.linkedProviders;
            this.written = written;
        }

        @JsonValue
        public RawValue raw() {
            return written.value();
        }
    }

    /**
     * A provider of a listing, with the fields of the DTO it was made from, written as the JSON of that DTO
     */
    public static final class WrittenProviderDescriptionDTO extends CompleteProviderDescriptionDTO {
        private final Written written;

        WrittenProviderDescriptionDTO(final CompleteProviderDescriptionDTO dto, final Written written) {
            this.name = dto.name;
            this.location = dto.location;
            this.icon = dto.icon;
            this.friendlyName = dto.friendlyName;
            this.services = dto.services;
            this.linkedProviders = dto.linkedProviders;
            this.written = written;
        }

        @JsonValue
        public RawValue raw() {
            return written.value();
        }
    }
}
