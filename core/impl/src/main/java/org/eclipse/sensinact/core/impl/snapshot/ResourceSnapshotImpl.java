/*********************************************************************
* Copyright (c) 2023 Contributors to the Eclipse Foundation.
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

package org.eclipse.sensinact.core.impl.snapshot;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.ETypedElement;
import org.eclipse.sensinact.core.model.ResourceType;
import org.eclipse.sensinact.core.model.ValueType;
import org.eclipse.sensinact.core.model.impl.ResourceImpl;
import org.eclipse.sensinact.core.model.nexus.emf.EMFUtil;
import org.eclipse.sensinact.core.snapshot.ProviderSnapshot;
import org.eclipse.sensinact.core.snapshot.ResourceSnapshot;
import org.eclipse.sensinact.core.twin.DefaultTimedValue;
import org.eclipse.sensinact.core.twin.TimedValue;
import org.eclipse.sensinact.model.core.provider.Metadata;
import org.eclipse.sensinact.model.core.provider.Service;

public class ResourceSnapshotImpl extends AbstractSnapshot implements ResourceSnapshot {

    /**
     * Associated value
     */
    private TimedValue<?> rcValue;

    /**
     * Parent service
     */
    private final ServiceSnapshotImpl service;

    /**
     * Resource feature
     */
    private final ETypedElement rcFeature;

    /**
     * Resource metadata: made when first asked for, or when the snapshot is sealed
     */
    private Map<String, Object> metadata;

    /** The live metadata of the resource, read only until the snapshot is sealed */
    private Metadata liveMetadata;

    /**
     * Resource content type
     */
    private final Class<?> type;

    /**
     * Resource type (action, property, ...)
     */
    private final ResourceType resourceType;

    /**
     * Resource value type (read-only, read-write)
     */
    private final ValueType valueType;

    public ResourceSnapshotImpl(final ServiceSnapshotImpl parent, final ETypedElement rcFeature,
            final Instant snapshotInstant) {
        this(parent, rcFeature, snapshotInstant, false);
    }

    /**
     * @param parent          the snapshot of the service
     * @param rcFeature       the feature of the resource
     * @param snapshotInstant the time of the snapshot
     * @param lazy            when true, the metadata map is made when first asked for or when the snapshot is sealed,
     *                        which must then be done in the command that takes it
     */
    public ResourceSnapshotImpl(final ServiceSnapshotImpl parent, final ETypedElement rcFeature,
            final Instant snapshotInstant, final boolean lazy) {
        super(rcFeature.getName(), snapshotInstant);
        this.service = parent;
        this.rcFeature = rcFeature;
        this.type = rcFeature.getEType().getInstanceClass();
        this.resourceType = ResourceImpl.findResourceType(rcFeature);

        // TODO: get it from the resource description
        this.valueType = ValueType.UPDATABLE;

        Service modelService = parent.getModelService();
        Metadata rcMetadata = modelService == null ? null : modelService.getMetadata().get(rcFeature);
        if (lazy) {
            // Most resources of a filtered snapshot are dropped before anyone reads their metadata
            this.liveMetadata = rcMetadata;
        } else {
            // Made now: the stored metadata is live and is not thread safe, a snapshot must keep the values it had.
            // The map is already a new one, so it is not copied again
            this.metadata = EMFUtil.toMetadataAttributesToMap(rcMetadata, rcFeature);
        }
    }

    /**
     * A copy of a sealed resource snapshot under another parent, with or without its value. The copy is sealed and
     * shares the metadata of the original.
     *
     * @param parent    the new parent
     * @param base      the sealed resource snapshot to copy
     * @param withValue <code>false</code> to give the copy no value, as if never set
     */
    public ResourceSnapshotImpl(final ServiceSnapshotImpl parent, final ResourceSnapshotImpl base,
            final boolean withValue) {
        super(base.getName(), parent.getSnapshotTime());
        this.service = parent;
        this.rcFeature = base.rcFeature;
        this.type = base.type;
        this.resourceType = base.resourceType;
        this.valueType = base.valueType;
        this.metadata = base.metadata;
        this.rcValue = withValue || resourceType == ResourceType.ACTION ? base.rcValue : new DefaultTimedValue<>();
    }

    /**
     * The live metadata of the resource, for the timestamp of its value: only until the snapshot is sealed
     *
     * @return the live metadata, or <code>null</code> once sealed or if the snapshot was not lazy
     */
    public Metadata getLiveMetadata() {
        return liveMetadata;
    }

    /**
     * Makes the snapshot independent from the live model, in the command that takes it
     */
    public void seal() {
        if (metadata == null) {
            metadata = EMFUtil.toMetadataAttributesToMap(liveMetadata, rcFeature);
        }
        metadata = Collections.unmodifiableMap(metadata);
        liveMetadata = null;
    }

    @Override
    public String toString() {
        final ProviderSnapshot provider = service.getProvider();
        return String.format("ResourceSnapshot(%s/%s/%s/%s, %s)", provider.getModelName(), provider.getName(),
                service.getName(), getName(), getSnapshotTime());
    }

    @Override
    public ServiceSnapshotImpl getService() {
        return service;
    }

    @Override
    public Map<String, Object> getMetadata() {
        if (metadata == null) {
            // Asked for by a filter, in the command that takes the snapshot
            metadata = EMFUtil.toMetadataAttributesToMap(liveMetadata, rcFeature);
        }
        return metadata;
    }

    @Override
    public TimedValue<?> getValue() {
        return rcValue;
    }

    public void setValue(final TimedValue<?> value) {
        this.rcValue = value;
    }

    @Override
    public boolean isSet() {
        return getValue() != null && getValue().getTimestamp() != null;
    }

    @Override
    public Class<?> getType() {
        return type;
    }

    public ETypedElement getFeature() {
        return rcFeature;
    }

    @Override
    public ResourceType getResourceType() {
        return resourceType;
    }

    @Override
    public ValueType getValueType() {
        return valueType;
    }

    @Override
    public List<Entry<String, Class<?>>> getArguments() {
        return resourceType == ResourceType.ACTION ? ResourceImpl.findActionParameters((EOperation)rcFeature) : null;
    }

    @Override
    public boolean isMultiple() {
        return rcFeature.isMany();
    }
}
