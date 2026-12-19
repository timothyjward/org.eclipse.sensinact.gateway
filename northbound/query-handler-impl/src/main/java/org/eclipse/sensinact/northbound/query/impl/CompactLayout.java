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

import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.sensinact.core.model.ResourceType;
import org.eclipse.sensinact.core.snapshot.LinkedProviderSnapshot;
import org.eclipse.sensinact.core.snapshot.ProviderSnapshot;
import org.eclipse.sensinact.core.snapshot.ResourceSnapshot;
import org.eclipse.sensinact.core.snapshot.ServiceSnapshot;
import org.eclipse.sensinact.core.twin.TimedValue;
import org.eclipse.sensinact.northbound.query.api.EResultType;
import org.eclipse.sensinact.northbound.query.dto.query.QuerySnapshotDTO.SnapshotLinkOption;
import org.eclipse.sensinact.northbound.query.dto.result.CompactResultDTO;
import org.eclipse.sensinact.northbound.query.api.EReadWriteMode;

/**
 * The layouts of <code>format=compact</code>: providers grouped by model package URI and model name, a
 * name given once as a key, metadata as an object, empty and absent items left out, short names for the usual types.
 */
final class CompactLayout {

    private static final Map<String, String> SHORT_TYPES = Map.of("java.lang.String", "string", "java.lang.Long",
            "long", "java.lang.Integer", "int", "java.lang.Double", "double", "java.lang.Float", "float",
            "java.lang.Boolean", "boolean", "java.time.Instant", "instant",
            "org.eclipse.sensinact.gateway.geojson.GeoJsonObject", "geojson", "java.lang.Object", "object");

    private CompactLayout() {
    }

    static String type(Class<?> c) {
        final String name = c.getName();
        return SHORT_TYPES.getOrDefault(name, name);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> model(Map<String, Map<String, Object>> models, ProviderSnapshot ps) {
        return (Map<String, Object>) models.computeIfAbsent(ps.getModelPackageUri(), k -> new LinkedHashMap<>())
                .computeIfAbsent(ps.getModelName(), k -> new LinkedHashMap<String, Object>());
    }

    /**
     * <pre>
     * {"models": {URI: {MODEL: {PROVIDER: {"services": {SERVICE: {RESOURCE: {"value", "timestamp", "type", "metadata"}}},
     *                                     "linkedProviders": [...]}}}}}
     * </pre>
     */
    static CompactResultDTO snapshot(Collection<ProviderSnapshot> snapshots, EnumSet<SnapshotLinkOption> linkOptions,
            boolean includeMetadata) {
        final CompactResultDTO result = new CompactResultDTO(EResultType.SNAPSHOT_COMPACT);
        result.uri = "/";
        result.statusCode = 200;
        result.models = new LinkedHashMap<>();
        for (ProviderSnapshot ps : snapshots) {
            final Map<String, Object> provider = new LinkedHashMap<>(4);
            final Map<String, Object> services = new LinkedHashMap<>();
            for (ServiceSnapshot ss : ps.getServices()) {
                final List<ResourceSnapshot> resources = ss.getResources();
                final Map<String, Object> service = new LinkedHashMap<>(resources.size() * 4 / 3 + 1);
                for (ResourceSnapshot rs : resources) {
                    service.put(rs.getName(), resource(rs, includeMetadata));
                }
                services.put(ss.getName(), service);
            }
            if (!services.isEmpty()) {
                provider.put("services", services);
            }
            final List<LinkedProviderSnapshot> links = ps.getLinkedProviders();
            if (!links.isEmpty()) {
                provider.put("linkedProviders", links.stream().map(lp -> link(lp, linkOptions)).toList());
            }
            model(result.models, ps).put(ps.getName(), provider);
        }
        return result;
    }

    private static Map<String, Object> resource(ResourceSnapshot rs, boolean includeMetadata) {
        final Map<String, Object> r = new LinkedHashMap<>(6);
        final TimedValue<?> tv = rs.getValue();
        if (tv != null && tv.getTimestamp() != null) {
            r.put("value", tv.getValue());
            r.put("timestamp", tv.getTimestamp().toEpochMilli());
        }
        r.put("type", type(rs.getType()));
        if (includeMetadata) {
            final Map<String, Object> md = rs.getMetadata();
            if (md != null && !md.isEmpty()) {
                Map<String, Object> out = null;
                for (Map.Entry<String, Object> e : md.entrySet()) {
                    if (!"timestamp".equals(e.getKey())) {
                        if (out == null) {
                            out = new LinkedHashMap<>();
                        }
                        out.put(e.getKey(), e.getValue());
                    }
                }
                if (out != null) {
                    r.put("metadata", out);
                }
            }
        }
        return r;
    }

    private static Map<String, Object> link(LinkedProviderSnapshot lp, EnumSet<SnapshotLinkOption> options) {
        final boolean full = options.contains(SnapshotLinkOption.FULL);
        final Map<String, Object> l = new LinkedHashMap<>(8);
        l.put("name", lp.getName());
        if (full || options.contains(SnapshotLinkOption.MODEL)) {
            l.put("model", lp.getModelName());
            l.put("modelPackageUri", lp.getModelPackageUri());
        }
        putIf(l, "friendlyName", full || options.contains(SnapshotLinkOption.FRIENDLY_NAME), lp.getFriendlyName());
        putIf(l, "description", full || options.contains(SnapshotLinkOption.DESCRIPTION), lp.getDescription());
        putIf(l, "icon", full || options.contains(SnapshotLinkOption.ICON), lp.getIcon());
        putIf(l, "location", full || options.contains(SnapshotLinkOption.LOCATION), lp.getLocation());
        return l;
    }

    private static void putIf(Map<String, Object> m, String key, boolean wanted, Object value) {
        if (wanted && value != null) {
            m.put(key, value);
        }
    }

    /**
     * The structure of the services is given once per model, and again for a provider only when it differs:
     *
     * <pre>
     * {"models": {URI: {MODEL: {"services": {SERVICE: {RESOURCE: "PROPERTY RO"}},
     *                           "providers": {PROVIDER: {"location", "friendlyName", "icon", "linkedProviders"}}}}}}
     * </pre>
     */
    @SuppressWarnings("unchecked")
    static CompactResultDTO listing(Collection<ProviderSnapshot> snapshots, List<String> attrs) {
        final CompactResultDTO result = new CompactResultDTO(EResultType.COMPLETE_LIST_COMPACT);
        result.uri = "/";
        result.statusCode = 200;
        result.models = new LinkedHashMap<>();
        for (ProviderSnapshot ps : snapshots) {
            final Map<String, Object> structure = new LinkedHashMap<>();
            final Map<String, Object> provider = new LinkedHashMap<>(4);
            for (ServiceSnapshot ss : ps.getServices()) {
                final Map<String, String> service = new LinkedHashMap<>();
                for (ResourceSnapshot rs : ss.getResources()) {
                    service.put(rs.getName(), rs.getResourceType() == ResourceType.ACTION ? "ACTION"
                            : rs.getResourceType() + " " + EReadWriteMode.fromValueType(rs.getValueType()));
                    if ("admin".equals(ss.getName())) {
                        admin(provider, rs, attrs);
                    }
                }
                structure.put(ss.getName(), service);
            }
            if (!ps.getLinkedProviders().isEmpty()) {
                provider.put("linkedProviders", ps.getLinkedProviders().stream().map(LinkedProviderSnapshot::getName)
                        .toList());
            }
            final Map<String, Object> model = model(result.models, ps);
            final Object common = model.putIfAbsent("services", structure);
            if (common != null && !common.equals(structure)) {
                provider.put("services", structure);
            }
            ((Map<String, Object>) model.computeIfAbsent("providers", k -> new LinkedHashMap<>())).put(ps.getName(),
                    provider);
        }
        return result;
    }

    private static void admin(Map<String, Object> provider, ResourceSnapshot rs, List<String> attrs) {
        final String name = rs.getName();
        final boolean wanted = switch (name) {
        case "location" -> attrs.isEmpty() || attrs.contains(name);
        case "friendlyName", "icon" -> attrs.contains(name);
        default -> false;
        };
        final TimedValue<?> tv = wanted ? rs.getValue() : null;
        if (tv != null && tv.getValue() != null) {
            provider.put(name, tv.getValue());
        }
    }

    static long epoch(Instant i) {
        return i == null ? 0L : i.toEpochMilli();
    }
}
